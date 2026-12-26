package mahmoudrihem.budget.decisionservice;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.audit.KafkaBudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.security.DecisionActorPrincipal;
import mahmoudrihem.budget.decisionservice.service.BudgetException;
import mahmoudrihem.budget.decisionservice.service.BudgetService;
import mahmoudrihem.budget.decisionservice.service.CategoryService;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetView;
import mahmoudrihem.budget.decisionservice.service.dto.CategoryView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.CreateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReactivateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateCategoryRequest;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false"
})
@AutoConfigureMockMvc
@Import(BudgetServiceTests.TestAuditConfiguration.class)
class BudgetServiceTests {
    @Autowired
    private BudgetService budgetService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private AllocationRepository allocationRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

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
    void callerSuppliedActorHeadersCannotAuthenticateManager() throws Exception {
        UUID actorId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/projects/{projectId}/budget", projectId)
                        .header("X-Actor-Id", actorId)
                        .header("X-Actor-Role", BudgetRole.PROJECT_MANAGER.name())
                        .header("X-Assigned-Project-Ids", projectId))
                .andExpect(status().isUnauthorized());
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
    void createsBudgetThroughHttpRouteWithTrustedPrincipal() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        mockMvc.perform(authorized(post("/api/v1/budgets"), new BudgetAccessContext(
                        actorId, BudgetRole.PROJECT_MANAGER, Set.of(projectId), UUID.randomUUID()))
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
    void budgetMutationCommitsWithAuditOutboxWithoutWaitingForAuditService() {
        UUID projectId = UUID.randomUUID();
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("100.00")), manager(projectId));

        assertTrue(budgetRepository.findById(budget.id()).isPresent());
        BudgetAuditRecord record = auditPublisher.records.getLast();
        OutboxEvent event = outboxEventRepository.findById(record.eventId()).orElseThrow();
        assertEquals("audit.entity-action.v1", event.getEventType());
        assertEquals(budget.id(), event.getAggregateId());
        assertNull(event.getPublishedAt());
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

    @Test
    void categoryRoutesCreateReadUpdateArchiveAndReactivateWithKafkaAudit() throws Exception {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("1000.00")), actor);

        mockMvc.perform(authorized(post("/api/v1/budgets/{budgetId}/categories", budget.id()), actor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Travel\",\"limitAmount\":100.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Travel"))
                .andExpect(jsonPath("$.archived").value(false));

        UUID categoryId = categoryRepository.findByBudget_IdAndName(budget.id(), "Travel").orElseThrow().getId();
        mockMvc.perform(authorized(get("/api/v1/budgets/{budgetId}/categories", budget.id()), actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(categoryId.toString()));
        mockMvc.perform(authorized(get("/api/v1/categories/{categoryId}", categoryId), actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"));
        mockMvc.perform(authorized(put("/api/v1/categories/{categoryId}", categoryId), actor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Travel\",\"limitAmount\":80.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limitAmount").value(80.00));
        mockMvc.perform(authorized(post("/api/v1/categories/{categoryId}/archive", categoryId), actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true))
                .andExpect(jsonPath("$.limitAmount").value(0.00));
        mockMvc.perform(authorized(post("/api/v1/categories/{categoryId}/reactivate", categoryId), actor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newAvailableAmount\":25.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.limitAmount").value(25.00));

        BudgetAuditRecord categoryAudit = auditPublisher.records.getLast();
        assertEquals("CATEGORY_REACTIVATED", categoryAudit.action());
        assertEquals("CATEGORY", categoryAudit.entityType());
        OutboxEvent event = outboxEventRepository.findById(categoryAudit.eventId()).orElseThrow();
        assertEquals("audit.entity-action.v1", event.getEventType());
        assertEquals(categoryId, event.getAggregateId());
    }

    @Test
    void categoryLimitsRespectBudgetAndCommittedAllocationCapacity() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "EUR", new BigDecimal("100.00")), actor);
        CategoryView category = categoryService.createCategory(
                budget.id(), new CreateCategoryRequest("Supplies", new BigDecimal("80.00")), actor);

        BudgetException exceedsBudget = assertThrows(BudgetException.class, () -> categoryService.createCategory(
                budget.id(), new CreateCategoryRequest("Travel", new BigDecimal("21.00")), actor));
        assertEquals(BudgetException.Code.TOTAL_BELOW_CATEGORY_LIMITS, exceedsBudget.getCode());

        addAllocation(categoryRepository.findById(category.id()).orElseThrow(), new BigDecimal("60.00"), null, false);
        BudgetException belowCommitted = assertThrows(BudgetException.class, () -> categoryService.updateCategory(
                category.id(), new UpdateCategoryRequest("Supplies", new BigDecimal("59.00")), actor));
        assertEquals(BudgetException.Code.CATEGORY_LIMIT_BELOW_COMMITTED, belowCommitted.getCode());

        CategoryView increased = categoryService.updateCategory(
                category.id(), new UpdateCategoryRequest("Supplies", new BigDecimal("90.00")), actor);
        assertEquals(0, new BigDecimal("90.00").compareTo(increased.limitAmount()));
    }

    @Test
    void archiveReturnsUnusedLimitAndReactivationAddsNewFundsToHistoricalSpending() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "EUR", new BigDecimal("2000.00")), actor);
        CategoryView categoryView = categoryService.createCategory(
                budget.id(), new CreateCategoryRequest("Equipment", new BigDecimal("1000.00")), actor);
        Category category = categoryRepository.findById(categoryView.id()).orElseThrow();
        addAllocation(category, new BigDecimal("1000.00"), new BigDecimal("700.00"), true);

        CategoryView archived = categoryService.archiveCategory(category.getId(), actor);
        assertTrue(archived.archived());
        assertEquals(0, new BigDecimal("700.00").compareTo(archived.limitAmount()));

        CategoryView reactivated = categoryService.reactivateCategory(
                category.getId(), new ReactivateCategoryRequest(new BigDecimal("300.00")), actor);
        assertFalse(reactivated.archived());
        assertEquals(0, new BigDecimal("1000.00").compareTo(reactivated.limitAmount()));
    }

    @Test
    void categoriesWithPendingReviewsOrUnfinishedAllocationsCannotBeArchived() {
        UUID projectId = UUID.randomUUID();
        BudgetAccessContext actor = manager(projectId);
        BudgetView budget = budgetService.createBudget(
                new CreateBudgetRequest(projectId, "USD", new BigDecimal("1000.00")), actor);
        CategoryView pendingCategory = categoryService.createCategory(
                budget.id(), new CreateCategoryRequest("Pending", new BigDecimal("200.00")), actor);
        Category pending = categoryRepository.findById(pendingCategory.id()).orElseThrow();
        addReviewForCategory(budget, pending);

        BudgetException hasReview = assertThrows(BudgetException.class, () -> categoryService.archiveCategory(pending.getId(), actor));
        assertEquals(BudgetException.Code.CATEGORY_HAS_OPEN_WORK, hasReview.getCode());

        CategoryView activeCategory = categoryService.createCategory(
                budget.id(), new CreateCategoryRequest("Active", new BigDecimal("200.00")), actor);
        Category active = categoryRepository.findById(activeCategory.id()).orElseThrow();
        addAllocation(active, new BigDecimal("50.00"), null, false);
        BudgetException hasAllocation = assertThrows(BudgetException.class, () -> categoryService.archiveCategory(active.getId(), actor));
        assertEquals(BudgetException.Code.CATEGORY_HAS_OPEN_WORK, hasAllocation.getCode());

        BudgetException forbidden = assertThrows(BudgetException.class, () -> categoryService.getCategory(
                pending.getId(), manager(UUID.randomUUID())));
        assertEquals(BudgetException.Code.FORBIDDEN, forbidden.getCode());
    }

    private Category addCategory(BudgetView budgetView, BigDecimal amount) {
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budgetRepository.findById(budgetView.id()).orElseThrow());
        category.setName("Test category " + UUID.randomUUID());
        category.setLimitAmount(amount);
        category.setArchived(false);
        category.setCreatedAt(Instant.now());
        category.setUpdatedAt(Instant.now());
        return categoryRepository.saveAndFlush(category);
    }

    private void addAllocation(Category category, BigDecimal approved, BigDecimal finalSpent, boolean completed) {
        Instant now = Instant.now();
        Allocation allocation = new Allocation();
        allocation.setId(UUID.randomUUID());
        allocation.setCategory(category);
        allocation.setOriginalRequestId(UUID.randomUUID());
        allocation.setEmployeeId(UUID.randomUUID());
        allocation.setApprovedAmount(approved);
        allocation.setFinalSpentAmount(finalSpent);
        allocation.setDeadline(now.plusSeconds(3600));
        allocation.setCompletedAt(completed ? now : null);
        allocation.setStatus(completed ? AllocationStatus.CLOSED : AllocationStatus.ACTIVE);
        allocation.setCreatedAt(now);
        allocation.setUpdatedAt(now);
        allocationRepository.saveAndFlush(allocation);
    }

    private void addReviewForCategory(BudgetView budgetView, Category category) {
        UUID requestId = UUID.randomUUID();
        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(requestId);
        review.setOriginalRequestId(requestId);
        review.setProjectId(budgetView.projectId());
        review.setEmployeeId(UUID.randomUUID());
        review.setBudget(budgetRepository.findById(budgetView.id()).orElseThrow());
        review.setCategory(category);
        review.setType(ReviewType.INITIAL_SUBMISSION);
        review.setRequestedAmount(new BigDecimal("50.00"));
        review.setCreatedAt(Instant.now());
        reviewRepository.saveAndFlush(review);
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

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request, BudgetAccessContext actor) {
        return request.principal(new TestDecisionActorPrincipal(actor.actorId(), actor.role(), actor.assignedProjectIds()));
    }

    private record TestDecisionActorPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestAuditConfiguration {
        @Bean
        @Primary
        RecordingAuditPublisher recordingAuditPublisher(KafkaBudgetAuditPublisher publisher) {
            return new RecordingAuditPublisher(publisher);
        }
    }

    static class RecordingAuditPublisher implements BudgetAuditPublisher {
        private final List<BudgetAuditRecord> records = new CopyOnWriteArrayList<>();
        private final KafkaBudgetAuditPublisher publisher;

        RecordingAuditPublisher(KafkaBudgetAuditPublisher publisher) {
            this.publisher = publisher;
        }

        @Override
        public void publish(BudgetAuditRecord record) {
            publisher.publish(record);
            records.add(record);
        }
    }
}