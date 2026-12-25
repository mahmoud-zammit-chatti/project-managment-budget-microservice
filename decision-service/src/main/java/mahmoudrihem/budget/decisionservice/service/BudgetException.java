package mahmoudrihem.budget.decisionservice.service;

public class BudgetException extends RuntimeException {
    public enum Code {
        NOT_FOUND,
        FORBIDDEN,
        INVALID_REQUEST,
        PROJECT_BUDGET_EXISTS,
        DEPENDENTS_EXIST,
        TOTAL_BELOW_CATEGORY_LIMITS,
        CATEGORY_NOT_FOUND,
        CATEGORY_NAME_EXISTS,
        CATEGORY_ARCHIVED,
        CATEGORY_NOT_ARCHIVED,
        CATEGORY_HAS_OPEN_WORK,
        CATEGORY_LIMIT_BELOW_COMMITTED,
        CATEGORY_NOT_IN_BUDGET,
        CATEGORY_CAPACITY_INSUFFICIENT,
        REVIEW_NOT_FOUND,
        ALLOCATION_NOT_FOUND,
        ALLOCATION_NOT_OPEN,
        FINAL_SPENDING_ALREADY_PENDING,
        SELF_APPROVAL,
        INVALID_AMOUNT,
        INVALID_CURRENCY
    }

    private final Code code;

    public BudgetException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public BudgetException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}