package mahmoudrihem.budget.decisionservice.expense;

import mahmoudrihem.budget.decisionservice.ai.AiClassificationWorkService;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.domain.InboxEvent;
import mahmoudrihem.budget.decisionservice.domain.ProcessedRequest;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.InboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ProcessedRequestRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class ExpenseSubmissionIntakeService {
    public static final String SUBMISSION_EVENT_TYPE = "expense.request.submitted.v1";
    private static final int MAX_EXPENSE_INTEGER_DIGITS = 16;
    private static final int MAX_EXPENSE_FRACTION_DIGITS = 3;
    private static final int MAX_DECISION_INTEGER_DIGITS = 15;

    private final InboxEventRepository inboxEventRepository;
    private final ProcessedRequestRepository processedRequestRepository;
    private final BudgetRepository budgetRepository;
    private final ReviewRepository reviewRepository;
    private final AiClassificationWorkService aiClassificationWorkService;
    private final BudgetAuditPublisher auditPublisher;
    private final ExpenseDecisionOutboxPublisher decisionOutboxPublisher;

    public ExpenseSubmissionIntakeService(
            InboxEventRepository inboxEventRepository,
            ProcessedRequestRepository processedRequestRepository,
            BudgetRepository budgetRepository,
            ReviewRepository reviewRepository,
            AiClassificationWorkService aiClassificationWorkService,
            BudgetAuditPublisher auditPublisher,
            ExpenseDecisionOutboxPublisher decisionOutboxPublisher
    ) {
        this.inboxEventRepository = inboxEventRepository;
        this.processedRequestRepository = processedRequestRepository;
        this.budgetRepository = budgetRepository;
        this.reviewRepository = reviewRepository;
        this.aiClassificationWorkService = aiClassificationWorkService;
        this.auditPublisher = auditPublisher;
        this.decisionOutboxPublisher = decisionOutboxPublisher;
    }

    @Transactional
    public ExpenseSubmissionResult handle(ExpenseSubmissionEvent event) {
        validate(event);
        if (inboxEventRepository.existsById(event.eventId())) {
            return ExpenseSubmissionResult.DUPLICATE_EVENT;
        }

        Instant now = Instant.now();
        InboxEvent inboxEvent = new InboxEvent();
        inboxEvent.setEventId(event.eventId());
        inboxEvent.setReceivedAt(now);
        inboxEventRepository.saveAndFlush(inboxEvent);

        if (processedRequestRepository.existsById(event.requestId())) {
            return ExpenseSubmissionResult.DUPLICATE_REQUEST;
        }

        ProcessedRequest processedRequest = new ProcessedRequest();
        processedRequest.setRequestId(event.requestId());
        processedRequest.setProcessedAt(now);
        processedRequestRepository.saveAndFlush(processedRequest);

        Budget budget = budgetRepository.findByProjectId(event.projectId()).orElse(null);
        if (budget == null) {
            rejectWithoutBudget(event, now);
            return ExpenseSubmissionResult.REJECTED_NO_BUDGET;
        }

        if (!budget.getCurrency().equals(event.currency())) {
            String reason = "Expense currency does not match the project budget currency.";
            rejectSubmission(event, "CURRENCY_MISMATCH", reason, now);
            return ExpenseSubmissionResult.REJECTED_CURRENCY_MISMATCH;
        }
        if (event.amount().precision() - event.amount().scale() > MAX_DECISION_INTEGER_DIGITS
                || !CurrencyPrecision.isValid(budget.getCurrency(), event.amount())) {
            String reason = "The amount exceeds Decision Service's supported precision for the budget currency.";
            rejectSubmission(event, "INVALID_CURRENCY_PRECISION", reason, now);
            return ExpenseSubmissionResult.REJECTED_INVALID_AMOUNT;
        }
        Review review = createReview(event, budget, now);
        reviewRepository.saveAndFlush(review);
        aiClassificationWorkService.enqueue(event.requestId(), review, budget, event.title(), event.reason(), now);
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "REVIEW", review.getId().toString(), "EXPENSE_REVIEW_CREATED",
                event.projectId(), event.employeeId(), BudgetRole.EMPLOYEE, now, event.correlationId(),
                Map.of(
                        "requestId", event.requestId().toString(),
                        "budgetId", budget.getId().toString(),
                        "amount", event.amount().toPlainString(),
                        "currency", budget.getCurrency()
                )
        ));
        return ExpenseSubmissionResult.REVIEW_CREATED;
    }

    private void rejectWithoutBudget(ExpenseSubmissionEvent event, Instant now) {
        decisionOutboxPublisher.publishNoBudgetRejection(event, now);
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "EXPENSE_REQUEST", event.requestId().toString(),
                "EXPENSE_REQUEST_REJECTED_NO_BUDGET", event.projectId(), event.employeeId(),
                BudgetRole.EMPLOYEE, now, event.correlationId(),
                Map.of("reasonCode", "NO_PROJECT_BUDGET", "amount", event.amount().toPlainString())
        ));
    }

    private void rejectSubmission(ExpenseSubmissionEvent event, String reasonCode, String reason, Instant now) {
        decisionOutboxPublisher.publishSubmissionRejection(event, reasonCode, reason, now);
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "EXPENSE_REQUEST", event.requestId().toString(),
                "EXPENSE_REQUEST_REJECTED_" + reasonCode, event.projectId(), event.employeeId(),
                BudgetRole.EMPLOYEE, now, event.correlationId(),
                Map.of("reasonCode", reasonCode, "reason", reason,
                        "amount", event.amount().toPlainString(), "currency", event.currency())
        ));
    }

    private static Review createReview(ExpenseSubmissionEvent event, Budget budget, Instant now) {
        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(event.requestId());
        review.setOriginalRequestId(event.requestId());
        review.setProjectId(event.projectId());
        review.setEmployeeId(event.employeeId());
        review.setBudget(budget);
        review.setTitle(event.title());
        review.setReason(event.reason());
        review.setType(ReviewType.INITIAL_SUBMISSION);
        review.setRequestedAmount(event.amount());
        review.setCreatedAt(now);
        return review;
    }

    private static void validate(ExpenseSubmissionEvent event) {
        if (event == null || event.eventId() == null || !SUBMISSION_EVENT_TYPE.equals(event.eventType())
                || event.eventVersion() != 1 || event.requestId() == null || event.employeeId() == null
                || event.projectId() == null || event.correlationId() == null || event.occurredAt() == null
                || event.currency() == null || !event.currency().matches("[A-Z]{3}")
                || event.title() == null || event.title().isBlank() || event.reason() == null || event.reason().isBlank()) {
            throw new IllegalArgumentException("Expense submission event is missing required version 1 fields");
        }
        BigDecimal amount = event.amount();
        if (amount == null || amount.signum() <= 0 || amount.precision() - amount.scale() > MAX_EXPENSE_INTEGER_DIGITS
                || amount.scale() > MAX_EXPENSE_FRACTION_DIGITS) {
            throw new IllegalArgumentException("Expense amount must be positive and fit numeric(19,4)");
        }
    }
}