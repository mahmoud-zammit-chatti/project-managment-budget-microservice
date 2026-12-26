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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Component
public class ExpenseAllocationOutboxPublisher {
    public static final String ALLOCATION_EXPIRED_EVENT_TYPE = "expense.allocation.expired.v1";
    public static final String SPENDING_UPDATE_REJECTED_EVENT_TYPE = "expense.allocation.spending-update.rejected.v1";
    public static final String FINAL_AMOUNT_APPROVED_EVENT_TYPE = "expense.allocation.final-amount.approved.v1";
    public static final String FINAL_AMOUNT_REJECTED_EVENT_TYPE = "expense.allocation.final-amount.rejected.v1";
    public static final String ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE = "expense.allocation.additional-funding.approved.v1";
    public static final String ADDITIONAL_FUNDING_REJECTED_EVENT_TYPE = "expense.allocation.additional-funding.rejected.v1";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public ExpenseAllocationOutboxPublisher(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishExpired(Allocation allocation, UUID correlationId, Instant occurredAt) {
        UUID effectiveCorrelationId = correlationId == null ? UUID.randomUUID() : correlationId;
        save(event(ALLOCATION_EXPIRED_EVENT_TYPE, allocation, null, "EXPIRED", null, null,
                allocation.getAmountSpent(), null, null, allocation.getStatus().name(), effectiveCorrelationId, occurredAt,
                "decision-service"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishSpendingUpdateRejected(
            Allocation allocation, UUID updateEventId, BigDecimal amountSpent,
            String reasonCode, String reason, UUID correlationId, Instant occurredAt
    ) {
        AllocationLifecycleEvent event = new AllocationLifecycleEvent(
                UUID.randomUUID(), SPENDING_UPDATE_REJECTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), updateEventId, allocation.getId(), allocation.getEmployeeId(),
                allocation.getCategory().getBudget().getProjectId(),
                allocation.getCategory().getBudget().getCurrency(), "REJECTED", reasonCode, reason,
                allocation.getApprovedAmount(), amountSpent, null, null, allocation.getStatus().name(),
                allocation.getDeadline(), correlationId, occurredAt, allocation.getEmployeeId().toString()
        );
        save(event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishFinalAmountApproved(
            Review review, BigDecimal releasedAmount, UUID actorId, UUID correlationId, Instant occurredAt
    ) {
        Allocation allocation = review.getAllocation();
        save(event(FINAL_AMOUNT_APPROVED_EVENT_TYPE, allocation, review.getRequestId(), "APPROVED",
                "FINAL_AMOUNT_APPROVED", null, allocation.getAmountSpent(), review.getRequestedAmount(),
                releasedAmount, allocation.getStatus().name(), correlationId, occurredAt, actorId.toString()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishFinalAmountRejected(
            Review review, String reason, UUID actorId, UUID correlationId, Instant occurredAt
    ) {
        Allocation allocation = review.getAllocation();
        publishFinalAmountRejected(allocation, review.getRequestId(), review.getRequestedAmount(),
                "FINAL_AMOUNT_REJECTED", reason, actorId.toString(), correlationId, occurredAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishFinalAmountRejected(
            Allocation allocation, UUID submissionId, BigDecimal finalAmount,
            String reasonCode, String reason, UUID correlationId, Instant occurredAt
    ) {
        publishFinalAmountRejected(allocation, submissionId, finalAmount, reasonCode, reason,
                "decision-service", correlationId, occurredAt);
    }

    private void publishFinalAmountRejected(
            Allocation allocation, UUID submissionId, BigDecimal finalAmount,
            String reasonCode, String reason, String actorId, UUID correlationId, Instant occurredAt
    ) {
        save(event(FINAL_AMOUNT_REJECTED_EVENT_TYPE, allocation, submissionId, "REJECTED", reasonCode,
                reason, allocation.getAmountSpent(), finalAmount, null, allocation.getStatus().name(),
                correlationId, occurredAt, actorId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishAdditionalFundingRejected(
            Allocation allocation, UUID fundingRequestId, BigDecimal additionalAmount,
            String reasonCode, String reason, UUID correlationId, Instant occurredAt
    ) {
        save(new AdditionalFundingDecisionEvent(
                UUID.randomUUID(), ADDITIONAL_FUNDING_REJECTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), fundingRequestId, allocation.getId(), allocation.getEmployeeId(),
                allocation.getCategory().getBudget().getProjectId(), "REJECTED", reasonCode, reason,
                additionalAmount, allocation.getApprovedAmount(), allocation.getCategory().getBudget().getCurrency(),
                allocation.getStatus().name(), allocation.getDeadline(),
                null, correlationId, occurredAt
        ));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishAdditionalFundingApproved(
            Review review, Allocation allocation, UUID invalidatedFinalSubmissionId,
            UUID correlationId, Instant occurredAt
    ) {
        save(new AdditionalFundingDecisionEvent(
                UUID.randomUUID(), ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), review.getRequestId(), allocation.getId(), allocation.getEmployeeId(),
                allocation.getCategory().getBudget().getProjectId(), "APPROVED", null, null,
                review.getRequestedAmount(), allocation.getApprovedAmount(),
                allocation.getCategory().getBudget().getCurrency(), allocation.getStatus().name(), allocation.getDeadline(),
                invalidatedFinalSubmissionId, correlationId, occurredAt
        ));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishAdditionalFundingManagerRejection(
            Review review, Allocation allocation, String reason, UUID correlationId, Instant occurredAt
    ) {
        save(new AdditionalFundingDecisionEvent(
                UUID.randomUUID(), ADDITIONAL_FUNDING_REJECTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), review.getRequestId(), allocation.getId(), allocation.getEmployeeId(),
                allocation.getCategory().getBudget().getProjectId(), "REJECTED", "MANAGER_REJECTED", reason,
                review.getRequestedAmount(), allocation.getApprovedAmount(),
                allocation.getCategory().getBudget().getCurrency(), allocation.getStatus().name(), allocation.getDeadline(),
                null, correlationId, occurredAt
        ));
    }

    private AllocationLifecycleEvent event(
            String eventType, Allocation allocation, UUID submissionId, String outcome,
            String reasonCode, String reason, BigDecimal amountSpent, BigDecimal finalAmount,
            BigDecimal releasedAmount, String status, UUID correlationId, Instant occurredAt, String actorId
    ) {
        return new AllocationLifecycleEvent(
                UUID.randomUUID(), eventType, 1, allocation.getOriginalRequestId(), submissionId,
                allocation.getId(), allocation.getEmployeeId(), allocation.getCategory().getBudget().getProjectId(),
                allocation.getCategory().getBudget().getCurrency(), outcome, reasonCode, reason,
                allocation.getApprovedAmount(), amountSpent, finalAmount,
                releasedAmount, status, allocation.getDeadline(), correlationId, occurredAt, actorId
        );
    }

    private void save(AllocationLifecycleEvent event) {
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(event.eventId());
        outboxEvent.setEventType(event.eventType());
        outboxEvent.setAggregateId(event.requestId());
        outboxEvent.setPayload(serialize(event));
        outboxEvent.setCreatedAt(event.occurredAt());
        outboxEventRepository.save(outboxEvent);
    }

    private void save(AdditionalFundingDecisionEvent event) {
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(event.eventId());
        outboxEvent.setEventType(event.eventType());
        outboxEvent.setAggregateId(event.requestId());
        outboxEvent.setPayload(serialize(event));
        outboxEvent.setCreatedAt(event.occurredAt());
        outboxEventRepository.save(outboxEvent);
    }

    private String serialize(AllocationLifecycleEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize allocation event " + event.eventId(), exception);
        }
    }

    private String serialize(AdditionalFundingDecisionEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize additional-funding event " + event.eventId(), exception);
        }
    }
}