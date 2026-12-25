package mahmoudrihem.budget.decisionservice;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.BudgetException;
import mahmoudrihem.budget.decisionservice.service.BudgetService;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateBudgetRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BudgetServiceTests.TestAuditConfiguration.class)
class BudgetServiceTests {
    @Autowired
    private BudgetService budgetService;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private RecordingAuditPublisher auditPublisher;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void clearAuditRecords() {
        auditPublisher.records.clear();
    }

    @Test
    void servesSwaggerUiAndOpenApiDescription() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/budgets'].get.responses['200'].content['application/json'].schema.type")
                        .value("array"));

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    void createsListsAndAuditsBudgetForAssignedManager() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);

        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "usd", new BigDecimal("1200.00")), actor);

        assertNotNull(budget.id());
        assertEquals("USD", budget.currency());
        assertEquals(0, new BigDecimal("1200.00").compareTo(budget.totalAmount()));
        assertEquals(List.of(budget.id()), budgetService.listBudgets(actor).stream().map(BudgetView::id).toList());
        assertEquals("BUDGET_CREATED", auditPublisher.records.getFirst().action());
        assertEquals(actor.actorId(), auditPublisher.records.getFirst().actorId());
    }

    @Test
    void auditsBudgetReadsAndEmptyListOperations() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("100.00")), actor);
        auditPublisher.records.clear();

        budgetService.getBudget(budget.id(), actor);
        budgetService.getBudgetForProject(projectId, actor);
        budgetService.listBudgets(actor);
        budgetService.listBudgets(new BudgetAccessContext(
                UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(), UUID.randomUUID()));

        assertEquals(List.of("BUDGET_READ", "BUDGET_READ", "BUDGET_LISTED", "BUDGET_LISTED"),
                auditPublisher.records.stream().map(BudgetAuditRecord::action).toList());
        assertEquals("0", auditPublisher.records.getLast().details().get("budgetCount"));
    }

    @Test
    void createsBudgetThroughHttpRouteWithTestIdentityHeaders() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/budgets")
                        .header("X-Actor-Id", actorId)
                        .header("X-Actor-Role", "PROJECT_MANAGER")
                        .header("X-Assigned-Project-Ids", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"projectId":"%s","currency":"USD","totalAmount":100.00}
                                """.formatted(projectId)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"));

        assertTrue(budgetRepository.findByProjectId(projectId).isPresent());
    }

    @Test
    void assignedAdministratorCanManageBudget() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext administrator = new BudgetAccessContext(
                UUID.randomUUID(), BudgetRole.ADMINISTRATOR, Set.of(projectId), UUID.randomUUID());

        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("100.00")), administrator);

        assertEquals(budget.id(), budgetService.getBudgetForProject(projectId, administrator).id());
    }

    @Test
    void rejectsDuplicateProjectBudgetAndUnassignedAccess() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext manager = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("100.00")), manager);

        BudgetException duplicate = assertThrows(BudgetException.class, () -> budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("200.00")), manager));
        assertEquals(BudgetException.Code.PROJECT_BUDGET_EXISTS, duplicate.getCode());

        BudgetAccessContext unassigned = manager(UUID.randomUUID());
        BudgetException forbidden = assertThrows(BudgetException.class, () -> budgetService.getBudget(budget.id(), unassigned));
        assertEquals(BudgetException.Code.FORBIDDEN, forbidden.getCode());

        BudgetAccessContext employee = new BudgetAccessContext(
                UUID.randomUUID(), BudgetRole.EMPLOYEE, Set.of(projectId), UUID.randomUUID());
        BudgetException wrongRole = assertThrows(BudgetException.class, () -> budgetService.getBudget(budget.id(), employee));
        assertEquals(BudgetException.Code.FORBIDDEN, wrongRole.getCode());
    }

    @Test
    void rejectsInvalidAmountsAndCurrencyPrecision() {
        UUID zeroProjectId = UUID.randomUUID();
        BudgetException zero = assertThrows(BudgetException.class, () -> budgetService.createBudget(
                new CreateBudgetRequest(zeroProjectId, "USD", BigDecimal.ZERO), manager(zeroProjectId)));
        assertEquals(BudgetException.Code.INVALID_AMOUNT, zero.getCode());

        UUID precisionProjectId = UUID.randomUUID();
        BudgetException precision = assertThrows(BudgetException.class, () -> budgetService.createBudget(
                new CreateBudgetRequest(precisionProjectId, "USD", new BigDecimal("12.345")), manager(precisionProjectId)));
        assertEquals(BudgetException.Code.INVALID_AMOUNT, precision.getCode());
        assertFalse(budgetRepository.findByProjectId(precisionProjectId).isPresent());
    }

    @Test
    void rejectsMissingBudgetIdsBeforeRepositoryAccess() {
        BudgetAccessContext actor = manager(UUID.randomUUID());

        BudgetException getError = assertThrows(BudgetException.class, () -> budgetService.getBudget(null, actor));
        assertEquals(BudgetException.Code.INVALID_REQUEST, getError.getCode());

        BudgetException updateError = assertThrows(BudgetException.class, () -> budgetService.updateBudget(
                null, new UpdateBudgetRequest(new BigDecimal("100.00")), actor));
        assertEquals(BudgetException.Code.INVALID_REQUEST, updateError.getCode());

        BudgetException deleteError = assertThrows(BudgetException.class, () -> budgetService.deleteBudget(null, actor));
        assertEquals(BudgetException.Code.INVALID_REQUEST, deleteError.getCode());
    }

    @Test
    void auditFailureDoesNotRollBackCommittedBudgetMutation() {
        UUID projectId = UUID.randomUUID();
        auditPublisher.failNext = true;

        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("100.00")), manager(projectId));

        assertTrue(budgetRepository.findById(budget.id()).isPresent());
        assertTrue(auditPublisher.records.isEmpty());
    }

    @Test
    void updatesOnlyWhenTotalCoversAllCategoryLimits() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "EUR", new BigDecimal("1000.00")), actor);
        addCategory(budget, new BigDecimal("600.00"));

        BudgetView updated = budgetService.updateBudget(budget.id(), new UpdateBudgetRequest(new BigDecimal("800.00")), actor);
        assertEquals(projectId, updated.projectId());
        assertEquals("EUR", updated.currency());
        assertEquals(0, new BigDecimal("800.00").compareTo(updated.totalAmount()));
        assertEquals("BUDGET_UPDATED", auditPublisher.records.getLast().action());

        BudgetException belowCategories = assertThrows(BudgetException.class, () -> budgetService.updateBudget(
                budget.id(), new UpdateBudgetRequest(new BigDecimal("599.00")), actor));
        assertEquals(BudgetException.Code.TOTAL_BELOW_CATEGORY_LIMITS, belowCategories.getCode());
        assertEquals(0, new BigDecimal("800.00").compareTo(budgetRepository.findById(budget.id()).orElseThrow().getTotalAmount()));
    }

    @Test
    void deletesOnlyBudgetsWithoutCategoriesOrReviews() {
        UUID emptyProjectId = UUID.randomUUID();
        BudgetView emptyBudget = budgetService.createBudget(
                new CreateBudgetRequest(emptyProjectId, "USD", new BigDecimal("500.00")), manager(emptyProjectId));
        budgetService.deleteBudget(emptyBudget.id(), manager(emptyProjectId));
        assertFalse(budgetRepository.findById(emptyBudget.id()).isPresent());
        assertEquals("BUDGET_DELETED", auditPublisher.records.getLast().action());

        UUID categoryProjectId = UUID.randomUUID();
        BudgetView categorizedBudget = budgetService.createBudget(
                new CreateBudgetRequest(categoryProjectId, "USD", new BigDecimal("500.00")), manager(categoryProjectId));
        addCategory(categorizedBudget, new BigDecimal("100.00"));
        BudgetException hasCategory = assertThrows(BudgetException.class, () -> budgetService.deleteBudget(
                categorizedBudget.id(), manager(categoryProjectId)));
        assertEquals(BudgetException.Code.DEPENDENTS_EXIST, hasCategory.getCode());

        UUID reviewProjectId = UUID.randomUUID();
        BudgetView reviewedBudget = budgetService.createBudget(
                new CreateBudgetRequest(reviewProjectId, "USD", new BigDecimal("500.00")), manager(reviewProjectId));
        addReview(reviewedBudget);
        BudgetException hasReview = assertThrows(BudgetException.class, () -> budgetService.deleteBudget(
                reviewedBudget.id(), manager(reviewProjectId)));
        assertEquals(BudgetException.Code.DEPENDENTS_EXIST, hasReview.getCode());
    }

    private void addCategory(BudgetView budgetView, BigDecimal amount) {
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budgetRepository.findById(budgetView.id()).orElseThrow());
        category.setName("Test category " + UUID.randomUUID());
        category.setLimitAmount(amount);
        category.setArchived(false);
        category.setCreatedAt(Instant.now());
        category.setUpdatedAt(Instant.now());
        categoryRepository.saveAndFlush(category);
    }

    private void addReview(BudgetView budgetView) {
        UUID requestId = UUID.randomUUID();
        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(requestId);
        review.setOriginalRequestId(requestId);
        review.setProjectId(budgetView.projectId());
        review.setEmployeeId(UUID.randomUUID());
        review.setBudget(budgetRepository.findById(budgetView.id()).orElseThrow());
        review.setType(ReviewType.INITIAL_SUBMISSION);
        review.setRequestedAmount(new BigDecimal("50.00"));
        review.setCreatedAt(Instant.now());
        reviewRepository.saveAndFlush(review);
    }

    private static BudgetAccessContext manager(UUID projectId) {
        return new BudgetAccessContext(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(projectId), UUID.randomUUID());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestAuditConfiguration {
        @Bean
        @Primary
        RecordingAuditPublisher recordingAuditPublisher() {
            return new RecordingAuditPublisher();
        }
    }

    static class RecordingAuditPublisher implements BudgetAuditPublisher {
        private final List<BudgetAuditRecord> records = new CopyOnWriteArrayList<>();
        private volatile boolean failNext;

        @Override
        public void publish(BudgetAuditRecord record) {
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("Audit Service unavailable");
            }
            records.add(record);
        }
    }
}