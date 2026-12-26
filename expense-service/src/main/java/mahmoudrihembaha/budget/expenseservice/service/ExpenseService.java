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
    public ExpenseResponse create(CreateExpenseRequest request, UUID employeeId) {
        Expense expense = new Expense(request.projectId(), employeeId.toString(), request.title(), request.reason(),
            request.requestedAmount(), request.currency());
        repository.saveAndFlush(expense);
        outbox.append(expense, EventType.EXPENSE_CREATED, expense.getRequestedAmount(), employeeId.toString());
        return ExpenseResponse.from(expense);
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(UUID requestId, UUID employeeId) {
        return ExpenseResponse.from(findOwnedExpense(requestId, employeeId));
    }

    @Transactional(readOnly = true)
    public ExpensePage list(UUID employeeId, Pageable pageable) {
        Page<Expense> expenses = repository.findByEmployeeId(employeeId.toString(), pageable);
        return ExpensePage.from(expenses.map(ExpenseResponse::from));
    }

    @Transactional
    public ExpenseResponse updateSpending(UUID requestId, UUID employeeId, BigDecimal amount) {
        Expense expense = findOwnedExpense(requestId, employeeId);
        expense.updateSpending(amount, Instant.now());
        outbox.append(expense, EventType.SPENDING_UPDATED, amount, employeeId.toString());
        repository.flush();
        return ExpenseResponse.from(expense);
    }

    @Transactional
    public ExpenseResponse finalizeSpending(UUID requestId, UUID employeeId, BigDecimal amount) {
        Expense expense = findOwnedExpense(requestId, employeeId);
        UUID submissionId = UUID.randomUUID();
        expense.submitFinalSpending(amount, submissionId, Instant.now());
        outbox.append(expense, EventType.SPENDING_FINALIZED, amount, employeeId.toString(), submissionId);
        repository.flush();
        return ExpenseResponse.from(expense);
    }

    private Expense findExpense(UUID requestId) {
        return repository.findById(requestId).orElseThrow(() -> new ExpenseNotFound(requestId));
    }

    private Expense findOwnedExpense(UUID requestId, UUID employeeId) {
        Expense expense = findExpense(requestId);
        if (employeeId == null || !employeeId.toString().equals(expense.getEmployeeId())) {
            throw new ExpenseNotFound(requestId);
        }
        return expense;
    }
}