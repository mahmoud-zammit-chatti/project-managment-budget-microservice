package mahmoudrihembaha.budget.expenseservice.outbox;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum EventType {
    EXPENSE_CREATED("expense.request.submitted.v1"),
    SPENDING_UPDATED("expense.allocation.spending-updated.v1"),
    SPENDING_FINALIZED("expense.allocation.final-amount-submitted.v1"),
    FINAL_AMOUNT_APPROVED("expense.allocation.final-amount.approved.v1"),
    FINAL_AMOUNT_REJECTED("expense.allocation.final-amount.rejected.v1"),
    EXPENSE_APPROVED("expense.request.approved.v1"),
    EXPENSE_REJECTED("expense.request.rejected.v1"),
    ALLOCATION_CREATED("expense.allocation.created.v1"),
    ALLOCATION_EXPIRED("expense.allocation.expired.v1"),
    UNUSED_AMOUNT_RELEASED("expense.allocation.unused-released.v1"),
    ADDITIONAL_FUNDING_APPROVED("expense.allocation.additional-funding.approved.v1"),
    ADDITIONAL_FUNDING_REJECTED("expense.allocation.additional-funding.rejected.v1");

    private final String wireType;

    EventType(String wireType) {
        this.wireType = wireType;
    }

    @JsonValue
    public String wireType() {
        return wireType;
    }

    @JsonCreator
    public static EventType fromWireType(String value) {
        for (EventType eventType : values()) {
            if (eventType.wireType.equals(value) || eventType.name().equals(value)) {
                return eventType;
            }
        }
        throw new IllegalArgumentException("Unknown expense event type: " + value);
    }
}