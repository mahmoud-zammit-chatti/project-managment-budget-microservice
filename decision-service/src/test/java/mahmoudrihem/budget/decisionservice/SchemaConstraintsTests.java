package mahmoudrihem.budget.decisionservice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false"
})
@Transactional
class SchemaConstraintsTests {
    @Autowired
    JdbcTemplate jdbc;

    private UUID budgetId;

    @BeforeEach
    void setUp() {
        budgetId = UUID.randomUUID();
        jdbc.update("insert into budgets (id, project_id, currency, total_amount, created_at, updated_at) values (?, ?, 'EUR', 1000, now(), now())", budgetId, UUID.randomUUID());
    }

    @Test
    void projectHasOnlyOneBudget() {
        UUID projectId = jdbc.queryForObject("select project_id from budgets where id = ?", UUID.class, budgetId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into budgets (id, project_id, currency, total_amount, created_at, updated_at) values (?, ?, 'EUR', 100, now(), now())", UUID.randomUUID(), projectId));
    }

    @Test
    void categoryNamesRemainReservedAfterArchiving() {
        jdbc.update("insert into categories (id, budget_id, name, limit_amount, archived, created_at, updated_at) values (?, ?, 'Travel', 0, true, now(), now())", UUID.randomUUID(), budgetId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into categories (id, budget_id, name, limit_amount, archived, created_at, updated_at) values (?, ?, 'Travel', 10, false, now(), now())", UUID.randomUUID(), budgetId));
    }

    @Test
    void activeCategoryMustHavePositiveLimit() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into categories (id, budget_id, name, limit_amount, archived, created_at, updated_at) values (?, ?, 'Travel', 0, false, now(), now())", UUID.randomUUID(), budgetId));
    }

    @Test
    void inboxDeduplicatesEventIds() {
        UUID eventId = UUID.randomUUID();
        jdbc.update("insert into inbox_events (event_id, received_at) values (?, now())", eventId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into inbox_events (event_id, received_at) values (?, now())", eventId));
    }

    @Test
    void initialReviewDoesNotRequireCategory() {
        UUID requestId = UUID.randomUUID();
        UUID projectId = jdbc.queryForObject("select project_id from budgets where id = ?", UUID.class, budgetId);
        jdbc.update("insert into reviews (id, request_id, original_request_id, project_id, employee_id, budget_id, type, requested_amount, created_at) values (?, ?, ?, ?, ?, ?, 'INITIAL_SUBMISSION', 10, now())",
                UUID.randomUUID(), requestId, requestId, projectId, UUID.randomUUID(), budgetId);
    }

    @Test
    void finalSpendingCannotExceedAllocation() {
        UUID categoryId = UUID.randomUUID();
        jdbc.update("insert into categories (id, budget_id, name, limit_amount, archived, created_at, updated_at) values (?, ?, 'Travel', 100, false, now(), now())", categoryId, budgetId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into allocations (id, category_id, original_request_id, employee_id, approved_amount, final_spent_amount, deadline, status, created_at, updated_at) values (?, ?, ?, ?, 10, 11, now(), 'ACTIVE', now(), now())",
                UUID.randomUUID(), categoryId, UUID.randomUUID(), UUID.randomUUID()));
    }
}