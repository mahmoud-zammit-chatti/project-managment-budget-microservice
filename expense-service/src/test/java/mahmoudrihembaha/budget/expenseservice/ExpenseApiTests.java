package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEvent;
import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEventService;
import mahmoudrihembaha.budget.expenseservice.kafka.KafkaTopics;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxRepository;
import mahmoudrihembaha.budget.expenseservice.outbox.DeliveryStatus;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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

    @Autowired
    private DecisionEventService decisionEvents;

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
            .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
            .andExpect(jsonPath("$.security[0].bearerAuth").isArray())
            .andExpect(jsonPath("$.paths['/api/expenses'].post.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses'].get.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}'].get.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}/spending'].patch.description").exists())
            .andExpect(jsonPath("$.paths['/api/expenses/{requestId}/finalize'].post.description").exists());
    }

    @Test
    void createsAndListsExpense() throws Exception {
        UUID employeeId = UUID.randomUUID();
        mvc.perform(asEmployee(post("/api/expenses"), employeeId).contentType(APPLICATION_JSON).content("""
            {"projectId":"11111111-1111-1111-1111-111111111111","title":"Training","reason":"Conference",
             "requestedAmount":400.125,"currency":"TND"}
            """))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.requestId").exists())
            .andExpect(jsonPath("$.status").value("PENDING_DECISION"));

        var saved = repository.findByEmployeeId(employeeId.toString(), PageRequest.of(0, 10)).getContent().getFirst();
        assertThat(saved.getProjectId()).isNotNull();
        var events = outbox.findByRequestId(saved.getRequestId());
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getKafkaStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(events.getFirst().getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);

        mvc.perform(get("/api/expenses")
                .header("X-Employee-Id", UUID.randomUUID())
                .header("X-Employee-Role", "EMPLOYEE"))
            .andExpect(status().isUnauthorized());
        mvc.perform(asEmployee(get("/api/expenses"), UUID.randomUUID()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        mvc.perform(asEmployee(get("/api/expenses"), employeeId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].employeeId").value(employeeId.toString()));
        mvc.perform(asEmployee(get("/api/expenses/{id}", saved.getRequestId()), employeeId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.requestId").value(saved.getRequestId().toString()));
        mvc.perform(asEmployee(get("/api/expenses/{id}", saved.getRequestId()), UUID.randomUUID()))
            .andExpect(status().isNotFound());
        mvc.perform(asEmployee(get("/api/expenses"), employeeId, false))
            .andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidInputAndUnknownRequest() throws Exception {
        mvc.perform(post("/api/expenses").header("X-Employee-Id", UUID.randomUUID().toString())
                .contentType(APPLICATION_JSON).content("""
            {"employeeId":"","title":"Training","reason":"Conference",
             "requestedAmount":-1,"currency":"tnd"}
            """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors").exists());

        UUID employeeId = UUID.randomUUID();
        mvc.perform(asEmployee(get("/api/expenses/{id}", UUID.randomUUID()), employeeId))
            .andExpect(status().isNotFound());
        mvc.perform(asEmployee(get("/api/expenses/not-a-uuid"), employeeId))
            .andExpect(status().isBadRequest());
        mvc.perform(asEmployee(get("/api/expenses"), "not-a-uuid"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void acceptsDatabaseScaleTrailingZerosOnDecisionAllocation() {
        Expense expense = new Expense(UUID.randomUUID(), UUID.randomUUID().toString(),
            "Travel", "Work trip", new BigDecimal("50.000"), "TND");
        UUID allocationId = UUID.randomUUID();
        expense.recordAllocation(allocationId, new BigDecimal("50.0000"), Instant.now().plusSeconds(3600));
        assertThat(expense.getAllocationId()).isEqualTo(allocationId);
        assertThat(expense.getAllocatedAmount()).isEqualByComparingTo("50.0000");
    }

    @Test
    void consumesDecisionApprovalWithDatabaseScaleTrailingZeros() {
        UUID employeeId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        Expense expense = repository.saveAndFlush(new Expense(projectId, employeeId.toString(),
            "Travel", "Work trip", new BigDecimal("100.000"), "TND"));
        UUID allocationId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        decisionEvents.process(KafkaTopics.DECISIONS, new DecisionEvent(
            eventId, EventType.EXPENSE_APPROVED.wireType(), 1, expense.getRequestId(), employeeId, projectId,
            "APPROVED", null, null, UUID.randomUUID(), allocationId, null, new BigDecimal("100.0000"),
            null, null, null, null, "TND", Instant.now().plusSeconds(3600), UUID.randomUUID(), Instant.now(),
            UUID.randomUUID().toString()));

        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.ALLOCATED);
        assertThat(expense.getAllocationId()).isEqualTo(allocationId);
        assertThat(expense.getAllocatedAmount()).isEqualByComparingTo("100.000");

        UUID submissionId = UUID.randomUUID();
        expense.submitFinalSpending(new BigDecimal("40.000"), submissionId, Instant.now());
        decisionEvents.process(KafkaTopics.DECISIONS, new DecisionEvent(
            UUID.randomUUID(), EventType.FINAL_AMOUNT_APPROVED.wireType(), 1, expense.getRequestId(), employeeId,
            projectId, "APPROVED", "FINAL_AMOUNT_APPROVED", null, null, allocationId, submissionId, null,
            new BigDecimal("40.0000"), new BigDecimal("40.0000"), null, null, "TND", null, UUID.randomUUID(),
            Instant.now(), UUID.randomUUID().toString()));
        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.FINALIZED);
        assertThat(expense.getFinalAmount()).isEqualByComparingTo("40.000");
    }

    @Test
    void appliesAdditionalFundingAndInvalidatesPendingFinalSubmission() {
        UUID employeeId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        Expense expense = repository.saveAndFlush(new Expense(projectId, employeeId.toString(),
            "Travel", "Work trip", new BigDecimal("100.000"), "TND"));
        UUID allocationId = UUID.randomUUID();
        expense.recordAllocation(allocationId, new BigDecimal("60.000"), Instant.now().plusSeconds(3600));
        UUID pendingSubmissionId = UUID.randomUUID();
        expense.submitFinalSpending(new BigDecimal("50.000"), pendingSubmissionId, Instant.now());
        repository.flush();

        Instant extendedDeadline = Instant.now().plusSeconds(7200);
        decisionEvents.process(KafkaTopics.DECISIONS, new DecisionEvent(
            UUID.randomUUID(), EventType.ADDITIONAL_FUNDING_APPROVED.wireType(), 1,
            expense.getRequestId(), employeeId, projectId, "APPROVED", null, null, null, allocationId, null,
            new BigDecimal("80.0000"), null, null, null, "ACTIVE", "TND", extendedDeadline,
            UUID.randomUUID(), Instant.now(), "decision-service", UUID.randomUUID(), new BigDecimal("20.0000"),
            pendingSubmissionId));

        assertThat(expense.getAllocatedAmount()).isEqualByComparingTo("80.000");
        assertThat(expense.getAllocationDeadline()).isEqualTo(extendedDeadline);
        assertThat(expense.getFinalSubmissionId()).isNull();
        assertThat(expense.getFinalAmount()).isNull();
        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.IN_PROGRESS);
    }

    @Test
    void updatesAndFinalizesWithinAllocation() throws Exception {
        UUID employeeId = UUID.randomUUID();
        Expense expense = new Expense(UUID.randomUUID(), employeeId.toString(), "Travel", "Work trip", new BigDecimal("100"), "TND");
        expense.recordAllocation(UUID.randomUUID(), new BigDecimal("100"), Instant.now().plusSeconds(3600));
        repository.saveAndFlush(expense);
        UUID id = expense.getRequestId();

        mvc.perform(asEmployee(patch("/api/expenses/{id}/spending", id), employeeId).contentType(APPLICATION_JSON)
                .content("{\"amount\":101}"))
            .andExpect(status().isConflict());
        mvc.perform(asEmployee(patch("/api/expenses/{id}/spending", id), employeeId).contentType(APPLICATION_JSON)
                .content("{\"amount\":60}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(asEmployee(post("/api/expenses/{id}/finalize", id), employeeId).contentType(APPLICATION_JSON)
                .content("{\"amount\":75}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING_FINAL_REVIEW"));
        UUID firstSubmissionId = expense.getFinalSubmissionId();
        decisionEvents.process(KafkaTopics.DECISIONS, new DecisionEvent(
            UUID.randomUUID(), EventType.FINAL_AMOUNT_REJECTED.wireType(), 1, id, employeeId, expense.getProjectId(),
            "REJECTED", "FINAL_AMOUNT_REJECTED", "Please correct the final amount.", null, expense.getAllocationId(),
            firstSubmissionId, null, null, new BigDecimal("75"), null, null, "TND", null, UUID.randomUUID(),
            Instant.now(), UUID.randomUUID().toString()));
        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.FINAL_AMOUNT_REJECTED);
        mvc.perform(asEmployee(post("/api/expenses/{id}/finalize", id), employeeId).contentType(APPLICATION_JSON)
                .content("{\"amount\":80}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING_FINAL_REVIEW"));
        UUID correctedSubmissionId = expense.getFinalSubmissionId();
        decisionEvents.process(KafkaTopics.DECISIONS, new DecisionEvent(
            UUID.randomUUID(), EventType.FINAL_AMOUNT_APPROVED.wireType(), 1, id, employeeId, expense.getProjectId(),
            "APPROVED", "FINAL_AMOUNT_APPROVED", null, null, expense.getAllocationId(), correctedSubmissionId,
            null, null, new BigDecimal("80"), null, null, "TND", null, UUID.randomUUID(), Instant.now(),
            UUID.randomUUID().toString()));
        mvc.perform(asEmployee(patch("/api/expenses/{id}/spending", id), employeeId).contentType(APPLICATION_JSON)
                .content("{\"amount\":70}"))
            .andExpect(status().isConflict());
        assertThat(expense.getStatus()).isEqualTo(ExpenseStatus.FINALIZED);
    }

    @Test
    void rejectsSpendingWithoutAllocationOrAfterDeadline() throws Exception {
        UUID pendingEmployee = UUID.randomUUID();
        UUID expiredEmployee = UUID.randomUUID();
        Expense pending = repository.saveAndFlush(new Expense(UUID.randomUUID(), pendingEmployee.toString(), "Travel", "Work trip", new BigDecimal("100"), "TND"));
        Expense expired = new Expense(UUID.randomUUID(), expiredEmployee.toString(), "Travel", "Work trip", new BigDecimal("100"), "TND");
        expired.recordAllocation(UUID.randomUUID(), new BigDecimal("100"), Instant.now().minusSeconds(1));
        repository.saveAndFlush(expired);

        mvc.perform(asEmployee(post("/api/expenses/{id}/finalize", pending.getRequestId()), pendingEmployee)
                .contentType(APPLICATION_JSON).content("{\"amount\":10}"))
            .andExpect(status().isConflict());
        mvc.perform(asEmployee(post("/api/expenses/{id}/finalize", expired.getRequestId()), expiredEmployee)
                .contentType(APPLICATION_JSON).content("{\"amount\":10}"))
            .andExpect(status().isConflict());
    }

    private static MockHttpServletRequestBuilder asEmployee(MockHttpServletRequestBuilder request, UUID employeeId) {
        return asEmployee(request, employeeId.toString(), true);
    }

    private static MockHttpServletRequestBuilder asEmployee(
            MockHttpServletRequestBuilder request, UUID employeeId, boolean employeeRole
    ) {
        return asEmployee(request, employeeId.toString(), employeeRole);
    }

    private static MockHttpServletRequestBuilder asEmployee(
            MockHttpServletRequestBuilder request, String principalName
    ) {
        return asEmployee(request, principalName, true);
    }

    private static MockHttpServletRequestBuilder asEmployee(
            MockHttpServletRequestBuilder request, String principalName, boolean employeeRole
    ) {
        return request.principal(() -> principalName).with(servletRequest -> {
            if (employeeRole) {
                servletRequest.addUserRole("EMPLOYEE");
            }
            return servletRequest;
        });
    }
}