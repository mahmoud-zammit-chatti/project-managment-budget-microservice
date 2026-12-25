package mahmoudrihembaha.budget.expenseservice.repository;

import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ExpenseRepository extends JpaRepository<Expense, UUID> {
    Page<Expense> findByEmployeeId(String employeeId, Pageable pageable);
}
