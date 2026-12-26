package mahmoudrihembaha.budget.expenseservice.exception;

import java.util.UUID;

public class ExpenseNotFound extends RuntimeException {
    public ExpenseNotFound(UUID requestId) {
        super("Expense " + requestId + " was not found.");
    }
}
