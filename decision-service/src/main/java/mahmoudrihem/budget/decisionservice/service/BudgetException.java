package mahmoudrihem.budget.decisionservice.service;

public class BudgetException extends RuntimeException {
    public enum Code {
        NOT_FOUND,
        FORBIDDEN,
        INVALID_REQUEST,
        PROJECT_BUDGET_EXISTS,
        DEPENDENTS_EXIST,
        TOTAL_BELOW_CATEGORY_LIMITS,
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