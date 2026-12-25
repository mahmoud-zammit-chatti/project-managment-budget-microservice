package mahmoudrihembaha.budget.expenseservice.service;

import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.dto.ExpensePage;
import mahmoudrihembaha.budget.expenseservice.dto.ExpenseResponse;
import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.exception.ExpenseNotFound;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxWriter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class ExpenseService {

    private final ExpenseRepository repository;
    private final OutboxWriter outbox;

    public ExpenseService(ExpenseRepository repository, OutboxWriter outbox) {
        this.repository = repository;
        this.outbox = outbox;
    }

    @Transactional
    public ExpenseResponse create(CreateExpenseRequest request) {
        Expense expense = new Expense(request.projectId(), request.employeeId(), request.title(), request.reason(),
            request.requestedAmount(), request.currency());
        repository.saveAndFlush(expense);
        outbox.append(expense, EventType.EXPENSE_CREATED, expense.getRequestedAmount(), expense.getEmployeeId());
        return ExpenseResponse.from(expense);
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(UUID requestId) {
        return ExpenseResponse.from(findExpense(requestId));
    }

    @Transactional(readOnly = true)
    public ExpensePage list(String employeeId, Pageable pageable) {
        Page<Expense> expenses = repository.findByEmployeeId(employeeId, pageable);
        return ExpensePage.from(expenses.map(ExpenseResponse::from));
    }

    @Transactional
    public ExpenseResponse updateSpending(UUID requestId, BigDecimal amount) {
        Expense expense = findExpense(requestId);
        expense.updateSpending(amount, Instant.now());
        outbox.append(expense, EventType.SPENDING_UPDATED, amount, expense.getEmployeeId());
        repository.flush();
        return ExpenseResponse.from(expense);
    }

    @Transactional
    public ExpenseResponse finalizeSpending(UUID requestId, BigDecimal amount) {
        Expense expense = findExpense(requestId);
        expense.finalizeSpending(amount, Instant.now());
        outbox.append(expense, EventType.SPENDING_FINALIZED, amount, expense.getEmployeeId());
        repository.flush();
        return ExpenseResponse.from(expense);
    }

    private Expense findExpense(UUID requestId) {
        return repository.findById(requestId).orElseThrow(() -> new ExpenseNotFound(requestId));
    }
}


