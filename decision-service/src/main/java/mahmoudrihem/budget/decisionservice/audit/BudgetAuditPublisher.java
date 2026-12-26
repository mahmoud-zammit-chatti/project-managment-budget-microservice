package mahmoudrihem.budget.decisionservice.audit;

public interface BudgetAuditPublisher {
    void publish(BudgetAuditRecord record);
}