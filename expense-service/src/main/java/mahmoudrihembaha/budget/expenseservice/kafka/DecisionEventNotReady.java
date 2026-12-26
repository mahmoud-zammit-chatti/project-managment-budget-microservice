package mahmoudrihembaha.budget.expenseservice.kafka;

public class DecisionEventNotReady extends RuntimeException {
    public DecisionEventNotReady() {
        super("The allocation event has not been applied yet.");
    }
}
