package mahmoudrihembaha.budget.expenseservice;

import jakarta.persistence.EntityManager;
import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("postgres-test")
@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@Transactional
class ExpensePostgresIntegrationTests {

    @Autowired
    private ExpenseRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndReloadsExpenseFromPostgres() {
        Expense expense = repository.saveAndFlush(new Expense(
            "employee-001", "Conference", "Training attendance",
            new BigDecimal("400.125"), "TND"
        ));
        var requestId = expense.getRequestId();
        entityManager.clear();

        Expense stored = repository.findById(requestId).orElseThrow();
        assertThat(requestId).isNotNull();
        assertThat(stored.getRequestedAmount()).isEqualByComparingTo("400.125");
        assertThat(stored.getStatus()).isEqualTo(ExpenseStatus.PENDING_DECISION);
        assertThat(stored.getCreatedAt()).isNotNull();
        assertThat(stored.getVersion()).isNotNull();
    }
}
