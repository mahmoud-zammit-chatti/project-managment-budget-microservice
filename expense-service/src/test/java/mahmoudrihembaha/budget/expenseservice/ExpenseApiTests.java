package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxRepository;
import mahmoudrihembaha.budget.expenseservice.outbox.DeliveryStatus;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExpenseApiTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ExpenseRepository repository;

    @Autowired
    private OutboxRepository outbox;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void documentsRestOperationsInOpenApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("Budget — Expense Service"))
            .andExpect(jsonPath("$.paths['/api/expenses'].post.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses'].get.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}'].get.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}/spending'].patch.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}/finalize'].post.description").exists());
    }

    @Test
    void createsAndListsExpense() throws Exception {
        mvc.perform(post("/api/expenses").contentType(APPLICATION_JSON).content("""
            {"projectId":"11111111-1111-1111-1111-111111111111","employeeId":"emp-1","title":"Training","reason":"Conference",
             "requestedAmount":400.125,"currency":"TND"}
            """))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.requestId").exists())
            .andExpect(jsonPath("$.status").value("PENDING_DECISION"));

        var saved = repository.findByEmployeeId("emp-1", PageRequest.of(0, 10)).getContent().getFirst();
        assertThat(saved.getProjectId()).isNotNull();
        var events = outbox.findByRequestId(saved.getRequestId());
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getKafkaStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(events.getFirst().getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);

        mvc.perform(get("/api/expenses")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses").param("employeeId", "another-employee"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        mvc.perform(get("/api/expenses").param("employeeId", "emp-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].employeeId").value("emp-1"));
    }

    @Test
    void rejectsInvalidInputAndUnknownRequest() throws Exception {
        mvc.perform(post("/api/expenses").contentType(APPLICATION_JSON).content("""
            {"employeeId":"","title":"Training","reason":"Conference",
             "requestedAmount":-1,"currency":"tnd"}
            """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors").exists());

        mvc.perform(get("/api/expenses/{id}", UUID.randomUUID()))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/expenses/not-a-uuid"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void updatesAndFinalizesWithinAllocation() throws Exception {
        Expense expense = new Expense(UUID.randomUUID(), "emp-2", "Travel", "Work trip", new BigDecimal("100"), "TND");
        expense.recordAllocation(UUID.randomUUID(), new BigDecimal("100"), Instant.now().plusSeconds(3600));
        repository.saveAndFlush(expense);
        UUID id = expense.getRequestId();

        mvc.perform(patch("/api/expenses/{id}/spending", id).contentType(APPLICATION_JSON)
                .content("{\"amount\":101}"))
            .andExpect(status().isConflict());
        mvc.perform(patch("/api/expenses/{id}/spending", id).contentType(APPLICATION_JSON)
                .content("{\"amount\":60}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post("/api/expenses/{id}/finalize", id).contentType(APPLICATION_JSON)
                .content("{\"amount\":75}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FINALIZED"));
        mvc.perform(patch("/api/expenses/{id}/spending", id).contentType(APPLICATION_JSON)
                .content("{\"amount\":70}"))
            .andExpect(status().isConflict());
        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.FINALIZED);
    }

    @Test
    void rejectsSpendingWithoutAllocationOrAfterDeadline() throws Exception {
        Expense pending = repository.saveAndFlush(new Expense(UUID.randomUUID(), "emp-3", "Travel", "Work trip", new BigDecimal("100"), "TND"));
        Expense expired = new Expense(UUID.randomUUID(), "emp-4", "Travel", "Work trip", new BigDecimal("100"), "TND");
        expired.recordAllocation(UUID.randomUUID(), new BigDecimal("100"), Instant.now().minusSeconds(1));
        repository.saveAndFlush(expired);

        for (UUID id : new UUID[]{pending.getRequestId(), expired.getRequestId()}) {
            mvc.perform(post("/api/expenses/{id}/finalize", id).contentType(APPLICATION_JSON)
                    .content("{\"amount\":10}"))
                .andExpect(status().isConflict());
        }
    }
}




