package mahmoudrihembaha.budget.expenseservice.outbox;

public enum EventType {
    EXPENSE_CREATED,
    SPENDING_UPDATED,
    SPENDING_FINALIZED,
    EXPENSE_APPROVED,
    EXPENSE_REJECTED,
    ALLOCATION_CREATED,
    ALLOCATION_EXPIRED,
    UNUSED_AMOUNT_RELEASED
}
