package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
public class ExpenseDecisionOutboxPublisher {
    public static final String EVENT_TYPE = "expense.request.rejected.v1";
    public static final String APPROVED_EVENT_TYPE = "expense.request.approved.v1";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public ExpenseDecisionOutboxPublisher(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishNoBudgetRejection(ExpenseSubmissionEvent submission, Instant occurredAt) {
        publishRejectedSubmission(submission, "NO_PROJECT_BUDGET", "No budget is configured for the project.",
                "decision-service", occurredAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishSubmissionRejection(
            ExpenseSubmissionEvent submission, String reasonCode, String reason, Instant occurredAt
    ) {
        publishRejectedSubmission(submission, reasonCode, reason, "decision-service", occurredAt);
    }

    private void publishRejectedSubmission(
            ExpenseSubmissionEvent submission, String reasonCode, String reason, String actorId, Instant occurredAt
    ) {
        ExpenseDecisionEvent event = new ExpenseDecisionEvent(
                UUID.randomUUID(), EVENT_TYPE, 1, submission.requestId(), submission.employeeId(),
                submission.projectId(), "REJECTED", reasonCode, reason, null, null, null,
                submission.currency(), null,
                submission.correlationId(), occurredAt, actorId
        );

        save(event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishApproval(Review review, Allocation allocation, UUID actorId, UUID correlationId, Instant occurredAt) {
        ExpenseDecisionEvent event = new ExpenseDecisionEvent(
                UUID.randomUUID(), APPROVED_EVENT_TYPE, 1, review.getOriginalRequestId(), review.getEmployeeId(),
                review.getProjectId(), "APPROVED", null, null, allocation.getCategory().getId(),
                allocation.getId(), allocation.getApprovedAmount(),
                allocation.getCategory().getBudget().getCurrency(), allocation.getDeadline(), correlationId, occurredAt,
                actorId.toString()
        );
        save(event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishRejection(Review review, String reason, UUID actorId, UUID correlationId, Instant occurredAt) {
        ExpenseDecisionEvent event = new ExpenseDecisionEvent(
                UUID.randomUUID(), EVENT_TYPE, 1, review.getOriginalRequestId(), review.getEmployeeId(),
                review.getProjectId(), "REJECTED", "MANAGER_REJECTED", reason,
                null, null, null, null, null,
                correlationId, occurredAt, actorId.toString()
        );
        save(event);
    }

    private void save(ExpenseDecisionEvent event) {
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(event.eventId());
        outboxEvent.setEventType(event.eventType());
        outboxEvent.setAggregateId(event.requestId());
        outboxEvent.setPayload(serialize(event));
        outboxEvent.setCreatedAt(event.occurredAt());
        outboxEventRepository.save(outboxEvent);
    }

    private String serialize(ExpenseDecisionEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize decision event " + event.eventId(), exception);
        }
    }
}