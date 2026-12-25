package mahmoudrihembaha.budget.expenseservice.kafka;

import mahmoudrihembaha.budget.expenseservice.outbox.EventType;

public final class KafkaTopics {
    private KafkaTopics() {}

    public static final String SUBMITTED = "expense.request.submitted.v1";
    public static final String APPROVED = "expense.request.approved.v1";
    public static final String REJECTED = "expense.request.rejected.v1";
    public static final String ALLOCATION_CREATED = "allocation.created.v1";
    public static final String ALLOCATION_EXPIRED = "allocation.expired.v1";
    public static final String UNUSED_RELEASED = "allocation.unused-released.v1";
    public static final String SPENDING_UPDATED = "expense.spending.updated.v1";
    public static final String SPENDING_FINALIZED = "expense.spending.finalized.v1";
    public static final String LIFECYCLE = "expense.lifecycle.v1";

    public static final String[] INCOMING = {
        APPROVED, REJECTED, ALLOCATION_CREATED, ALLOCATION_EXPIRED, UNUSED_RELEASED
    };

    public static String outgoing(EventType type) {
        return switch (type) {
            case EXPENSE_CREATED -> SUBMITTED;
            case SPENDING_UPDATED -> SPENDING_UPDATED;
            case SPENDING_FINALIZED -> SPENDING_FINALIZED;
            default -> LIFECYCLE;
        };
    }

    public static EventType incomingType(String topic) {
        return switch (topic) {
            case APPROVED -> EventType.EXPENSE_APPROVED;
            case REJECTED -> EventType.EXPENSE_REJECTED;
            case ALLOCATION_CREATED -> EventType.ALLOCATION_CREATED;
            case ALLOCATION_EXPIRED -> EventType.ALLOCATION_EXPIRED;
            case UNUSED_RELEASED -> EventType.UNUSED_AMOUNT_RELEASED;
            default -> throw new IllegalArgumentException("Unexpected topic");
        };
    }
}
