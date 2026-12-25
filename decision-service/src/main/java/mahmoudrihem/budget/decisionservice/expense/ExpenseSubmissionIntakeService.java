package mahmoudrihem.budget.decisionservice.expense;

import mahmoudrihem.budget.decisionservice.ai.AiCategoryClient;
import mahmoudrihem.budget.decisionservice.ai.CategoryCandidate;
import mahmoudrihem.budget.decisionservice.ai.CategoryRecommendation;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.domain.InboxEvent;
import mahmoudrihem.budget.decisionservice.domain.ProcessedRequest;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.InboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ProcessedRequestRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ExpenseSubmissionIntakeService {
    private static final Logger logger = LoggerFactory.getLogger(ExpenseSubmissionIntakeService.class);
    public static final String SUBMISSION_EVENT_TYPE = "expense.request.submitted.v1";
    private static final int MAX_INTEGER_DIGITS = 15;

    private final InboxEventRepository inboxEventRepository;
    private final ProcessedRequestRepository processedRequestRepository;
    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final ReviewRepository reviewRepository;
    private final AiCategoryClient aiCategoryClient;
    private final BudgetAuditPublisher auditPublisher;
    private final ExpenseDecisionOutboxPublisher decisionOutboxPublisher;

    public ExpenseSubmissionIntakeService(
            InboxEventRepository inboxEventRepository,
            ProcessedRequestRepository processedRequestRepository,
            BudgetRepository budgetRepository,
            CategoryRepository categoryRepository,
            ReviewRepository reviewRepository,
            AiCategoryClient aiCategoryClient,
            BudgetAuditPublisher auditPublisher,
            ExpenseDecisionOutboxPublisher decisionOutboxPublisher
    ) {
        this.inboxEventRepository = inboxEventRepository;
        this.processedRequestRepository = processedRequestRepository;
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.reviewRepository = reviewRepository;
        this.aiCategoryClient = aiCategoryClient;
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

        validateAmount(event.amount(), budget.getCurrency());
        Review review = createReview(event, budget, now);
        addRecommendation(event, budget, review);
        reviewRepository.saveAndFlush(review);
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

    private static Review createReview(ExpenseSubmissionEvent event, Budget budget, Instant now) {
        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(event.requestId());
        review.setOriginalRequestId(event.requestId());
        review.setProjectId(event.projectId());
        review.setEmployeeId(event.employeeId());
        review.setBudget(budget);
        review.setType(ReviewType.INITIAL_SUBMISSION);
        review.setRequestedAmount(event.amount());
        review.setCreatedAt(now);
        return review;
    }

    private void addRecommendation(ExpenseSubmissionEvent event, Budget budget, Review review) {
        List<Category> activeCategories = categoryRepository.findByBudgetId(budget.getId()).stream()
                .filter(category -> !category.isArchived())
                .toList();
        if (activeCategories.isEmpty()) {
            return;
        }

        List<CategoryCandidate> candidates = activeCategories.stream()
                .map(category -> new CategoryCandidate(category.getId(), category.getName()))
                .toList();
        try {
            CategoryRecommendation recommendation = aiCategoryClient.recommendCategory(
                    event.requestId(), event.projectId(), budget.getId(), event.title(), event.reason(), candidates);
            if (recommendation == null || recommendation.categoryId() == null
                    || !Double.isFinite(recommendation.confidence())
                    || recommendation.confidence() < 0 || recommendation.confidence() > 1) {
                logger.warn("AI returned an invalid category recommendation for request {}", event.requestId());
                return;
            }
            activeCategories.stream()
                    .filter(category -> category.getId().equals(recommendation.categoryId()))
                    .findFirst()
                    .ifPresentOrElse(category -> {
                        review.setSuggestedCategory(category);
                        review.setSuggestionConfidence(recommendation.confidence());
                        review.setSuggestionModelVersion(recommendation.modelVersion());
                        review.setSuggestionExplanation(recommendation.explanation());
                    }, () -> logger.warn("AI returned a category outside the candidate set for request {}", event.requestId()));
        } catch (RuntimeException exception) {
            logger.warn("AI category recommendation unavailable for request {}; review remains pending", event.requestId(), exception);
        }
    }

    private static void validate(ExpenseSubmissionEvent event) {
        if (event == null || event.eventId() == null || !SUBMISSION_EVENT_TYPE.equals(event.eventType())
                || event.eventVersion() != 1 || event.requestId() == null || event.employeeId() == null
                || event.projectId() == null || event.correlationId() == null || event.occurredAt() == null
                || event.title() == null || event.title().isBlank() || event.reason() == null || event.reason().isBlank()) {
            throw new IllegalArgumentException("Expense submission event is missing required version 1 fields");
        }
        BigDecimal amount = event.amount();
        if (amount == null || amount.signum() <= 0 || amount.precision() - amount.scale() > MAX_INTEGER_DIGITS
                || amount.stripTrailingZeros().scale() > 4) {
            throw new IllegalArgumentException("Expense amount must be positive and fit numeric(19,4)");
        }
    }

    private static void validateAmount(BigDecimal amount, String currency) {
        if (!CurrencyPrecision.isValid(currency, amount)) {
            throw new IllegalArgumentException("Expense amount must use the project budget currency's precision");
        }
    }
}
