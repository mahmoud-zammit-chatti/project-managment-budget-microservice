package mahmoudrihembaha.budget.expenseservice.kafka;

import jakarta.persistence.EntityManager;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxWriter;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import tools.jackson.databind.ObjectMapper;

@Service
public class DecisionEventService {

    private final ExpenseRepository expenses;
    private final ProcessedEventRepository processed;
    private final DeferredDecisionEventRepository deferredEvents;
    private final EntityManager entityManager;
    private final OutboxWriter outbox;
    private final ObjectMapper mapper;

    public DecisionEventService(ExpenseRepository expenses, ProcessedEventRepository processed,
                                DeferredDecisionEventRepository deferredEvents, EntityManager entityManager,
                                OutboxWriter outbox, ObjectMapper mapper) {
        this.expenses = expenses;
        this.processed = processed;
        this.deferredEvents = deferredEvents;
        this.entityManager = entityManager;
        this.outbox = outbox;
        this.mapper = mapper;
    }

    @Transactional
    public void process(String topic, DecisionEvent event) {
        EventType eventType = event == null ? null : KafkaTopics.incomingType(topic, event.eventType());
        if (event == null || event.eventId() == null || event.requestId() == null
            || event.projectId() == null || event.occurredAt() == null || event.eventVersion() != 1
            || (event.actorId() == null && event.employeeId() == null)
            || (KafkaTopics.DECISIONS.equals(topic)
                && (event.employeeId() == null || event.correlationId() == null))) {
            throw new IllegalArgumentException("Invalid decision event");
        }
        if (processed.existsById(event.eventId())) {
            deferredEvents.deleteByEventId(event.eventId());
            return;
        }
        var expense = expenses.findById(event.requestId())
            .orElse(null);
        if (expense == null) {
            defer(topic, event, "The expense request has not been persisted yet.");
            return;
        }
        if (!event.projectId().equals(expense.getProjectId())) {
            throw new IllegalArgumentException("Project does not match the expense");
        }
        if (event.employeeId() != null && !event.employeeId().toString().equals(expense.getEmployeeId())) {
            throw new IllegalArgumentException("Employee does not match the expense");
        }
        if ((eventType == EventType.ALLOCATION_EXPIRED
            || eventType == EventType.UNUSED_AMOUNT_RELEASED)
            && expense.getAllocationId() == null) {
            defer(topic, event, "The allocation event has not been applied yet.");
            return;
        }
        boolean publishLifecycle = true;
        switch (eventType) {
            case EXPENSE_APPROVED -> {
                expense.recordApproval();
                if (event.allocationId() != null) {
                    requireCurrency(expense.getCurrency(), event.currency());
                    expense.recordAllocation(event.allocationId(), event.approvedAmount(), event.deadline());
                }
            }
            case EXPENSE_REJECTED -> expense.recordRejection(event.reason());
            case ALLOCATION_CREATED -> {
                requireCurrency(expense.getCurrency(), event.currency());
                expense.recordAllocation(event.allocationId(), event.approvedAmount(), event.deadline());
            }
            case ALLOCATION_EXPIRED -> expense.recordExpiration(event.allocationId());
            case UNUSED_AMOUNT_RELEASED -> {
                expense.requireAllocation(event.allocationId());
                requireCurrency(expense.getCurrency(), event.currency());
                if (!hasValidAmountPrecision(event.releasedAmount())) {
                    throw new IllegalArgumentException("Invalid released amount");
                }
                // Decision Service owns the release and budget balance.
            }
            case ADDITIONAL_FUNDING_APPROVED -> {
                validateAdditionalFundingOutcome(event, expense, "APPROVED");
                expense.recordAdditionalFunding(event.allocationId(), event.approvedAmount(), event.deadline(),
                        event.invalidatedFinalSubmissionId());
            }
            case ADDITIONAL_FUNDING_REJECTED -> {
                validateAdditionalFundingOutcome(event, expense, "REJECTED");
                expense.requireAllocation(event.allocationId());
            }
            case FINAL_AMOUNT_APPROVED -> {
                validateFinalAmountOutcome(event, expense, "APPROVED");
                publishLifecycle = expense.recordFinalAmountApproval(
                        event.allocationId(), event.submissionId(), event.finalAmount());
            }
            case FINAL_AMOUNT_REJECTED -> {
                validateFinalAmountOutcome(event, expense, "REJECTED");
                publishLifecycle = expense.recordFinalAmountRejection(
                        event.allocationId(), event.submissionId(), event.finalAmount());
            }
            default -> throw new IllegalArgumentException("Unsupported decision event");
        }
        entityManager.persist(new ProcessedEvent(event.eventId(), event.requestId()));
        String actorId = event.actorId() == null ? "decision-service" : event.actorId();
        if (publishLifecycle) {
            var amount = switch (eventType) {
                case FINAL_AMOUNT_APPROVED, FINAL_AMOUNT_REJECTED -> event.finalAmount();
                case ADDITIONAL_FUNDING_APPROVED, ADDITIONAL_FUNDING_REJECTED -> event.additionalAmount();
                default -> event.approvedAmount();
            };
            outbox.append(expense, eventType, amount, actorId);
        }
        deferredEvents.deleteByEventId(event.eventId());
        // A concurrent duplicate fails the unique key and is safe to retry.
        entityManager.flush();
    }

    private void defer(String topic, DecisionEvent event, String reason) {
        var existing = deferredEvents.findByEventId(event.eventId()).orElse(null);
        Instant now = Instant.now();
        if (existing != null) {
            existing.recordRetry(now, reason);
            return;
        }
        try {
            deferredEvents.save(new DeferredDecisionEvent(
                    event.eventId(), event.requestId(), topic, mapper.writeValueAsString(event), now, reason));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Could not persist deferred decision event " + event.eventId(), exception);
        }
    }

    private void requireCurrency(String expected, String received) {
        if (!expected.equals(received)) {
            throw new IllegalArgumentException("Currency does not match the expense");
        }
    }

    private void validateFinalAmountOutcome(DecisionEvent event, mahmoudrihembaha.budget.expenseservice.entity.Expense expense,
                                            String outcome) {
        if (event.submissionId() == null || event.allocationId() == null || event.employeeId() == null
                || event.correlationId() == null || !outcome.equals(event.outcome())) {
            throw new IllegalArgumentException("Final amount outcome is missing required correlation fields");
        }
        requireCurrency(expense.getCurrency(), event.currency());
        if (!hasValidAmountPrecision(event.finalAmount())) {
            throw new IllegalArgumentException("Final amount outcome contains an invalid amount");
        }
    }

    private void validateAdditionalFundingOutcome(DecisionEvent event,
                                                  mahmoudrihembaha.budget.expenseservice.entity.Expense expense,
                                                  String outcome) {
        if (event.fundingRequestId() == null || event.additionalAmount() == null
                || event.additionalAmount().signum() <= 0 || event.allocationId() == null
                || event.employeeId() == null || event.correlationId() == null
                || event.deadline() == null || !outcome.equals(event.outcome())) {
            throw new IllegalArgumentException("Additional-funding outcome is missing required correlation fields");
        }
        requireCurrency(expense.getCurrency(), event.currency());
        if (!hasValidAmountPrecision(event.additionalAmount()) || !hasValidAmountPrecision(event.approvedAmount())) {
            throw new IllegalArgumentException("Additional-funding outcome contains an invalid amount");
        }
    }

    private boolean hasValidAmountPrecision(java.math.BigDecimal amount) {
        if (amount == null || amount.signum() < 0) {
            return false;
        }
        var normalized = amount.stripTrailingZeros();
        return normalized.scale() <= 3 && normalized.precision() - normalized.scale() <= 16;
    }
}