package mahmoudrihem.budget.decisionservice.expense;

public enum ExpenseSubmissionResult {
    REVIEW_CREATED,
    REJECTED_NO_BUDGET,
    REJECTED_CURRENCY_MISMATCH,
    REJECTED_INVALID_AMOUNT,
    DUPLICATE_EVENT,
    DUPLICATE_REQUEST
}
