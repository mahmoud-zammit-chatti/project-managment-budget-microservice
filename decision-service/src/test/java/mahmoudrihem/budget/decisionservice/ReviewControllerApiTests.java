package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAdditionalFundingRequestedEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationIntakeService;
import mahmoudrihem.budget.decisionservice.expense.ExpenseFinalAmountSubmittedEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionIntakeService;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.security.DecisionActorPrincipal;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveAdditionalFundingRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "decision-service.ai.grpc.dispatch-enabled=false",
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false",
        "decision-service.allocation.deadline.enabled=false"
})
@AutoConfigureMockMvc
class ReviewControllerApiTests {
    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    @Autowired private BudgetRepository budgetRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AllocationRepository allocationRepository;
    @Autowired private ReviewRepository reviewRepository;
    @Autowired private ExpenseSubmissionIntakeService submissionIntakeService;
    @Autowired private ExpenseAllocationIntakeService allocationIntakeService;

    @Test
    @Transactional
    void initialAndFinalReviewEndpointsHandleApprovalRejectionAndCorrection() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        DecisionActorPrincipal manager = manager(projectId);
        Budget budget = createBudget(projectId);
        Category category = createCategory(budget, "Equipment", "1000.00");

        UUID approvedRequestId = UUID.randomUUID();
        submissionIntakeService.handle(submission(approvedRequestId, projectId, employeeId, "100.00"));
        Review initialReview = reviewRepository.findByRequestId(approvedRequestId).orElseThrow();

        mockMvc.perform(get("/api/v1/reviews")
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestId").value(approvedRequestId.toString()));
        mockMvc.perform(get("/api/v1/reviews/{reviewId}", initialReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value(approvedRequestId.toString()));

        mockMvc.perform(post("/api/v1/reviews/{reviewId}/approve", initialReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApproveReviewRequest(
                                category.getId(), Instant.now().plusSeconds(3600)))))
                .andExpect(status().isOk());
        Allocation allocation = allocationRepository.findByOriginalRequestId(approvedRequestId).orElseThrow();

        UUID rejectedRequestId = UUID.randomUUID();
        submissionIntakeService.handle(submission(rejectedRequestId, projectId, employeeId, "30.00"));
        Review rejectedReview = reviewRepository.findByRequestId(rejectedRequestId).orElseThrow();
        mockMvc.perform(post("/api/v1/reviews/{reviewId}/reject", rejectedReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RejectReviewRequest("Not required"))))
                .andExpect(status().isOk());

        UUID firstSubmissionId = UUID.randomUUID();
        allocationIntakeService.handleFinalAmountSubmission(finalSubmission(
                allocation, employeeId, firstSubmissionId, "85.00"));
        Review finalReview = reviewRepository.findByRequestId(firstSubmissionId).orElseThrow();
        mockMvc.perform(get("/api/v1/reviews/final-spending")
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].submissionId").value(firstSubmissionId.toString()));
        mockMvc.perform(get("/api/v1/reviews/final-spending/{reviewId}", finalReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submissionId").value(firstSubmissionId.toString()));
        mockMvc.perform(post("/api/v1/reviews/{reviewId}/reject-final-spending", finalReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RejectReviewRequest("Please correct the total"))))
                .andExpect(status().isOk());

        UUID correctedSubmissionId = UUID.randomUUID();
        allocationIntakeService.handleFinalAmountSubmission(finalSubmission(
                allocation, employeeId, correctedSubmissionId, "80.00"));
        Review correctedReview = reviewRepository.findByRequestId(correctedSubmissionId).orElseThrow();
        mockMvc.perform(post("/api/v1/reviews/{reviewId}/approve-final-spending", correctedReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk());

        assertEquals(AllocationStatus.CLOSED,
                allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());
    }

    @Test
    @Transactional
    void additionalFundingEndpointsExposeAndDecidePendingRequests() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        DecisionActorPrincipal manager = manager(projectId);
        Budget budget = createBudget(projectId);
        Category category = createCategory(budget, "Travel", "1000.00");
        Allocation approvedAllocation = createAllocation(category, employeeId, "100.00");
        UUID approvedFundingId = UUID.randomUUID();
        allocationIntakeService.handleAdditionalFundingRequest(fundingRequest(
                approvedAllocation, approvedFundingId, employeeId, "50.00"));
        Review approvedReview = reviewRepository.findByRequestId(approvedFundingId).orElseThrow();

        mockMvc.perform(get("/api/v1/reviews/additional-funding")
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fundingRequestId").value(approvedFundingId.toString()));
        mockMvc.perform(get("/api/v1/reviews/additional-funding/{reviewId}", approvedReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fundingRequestId").value(approvedFundingId.toString()));
        mockMvc.perform(post("/api/v1/reviews/additional-funding/{reviewId}/approve", approvedReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ApproveAdditionalFundingRequest(
                                approvedAllocation.getDeadline().plusSeconds(3600)))))
                .andExpect(status().isOk());

        Allocation rejectedAllocation = createAllocation(category, employeeId, "100.00");
        UUID rejectedFundingId = UUID.randomUUID();
        allocationIntakeService.handleAdditionalFundingRequest(fundingRequest(
                rejectedAllocation, rejectedFundingId, employeeId, "25.00"));
        Review rejectedReview = reviewRepository.findByRequestId(rejectedFundingId).orElseThrow();
        mockMvc.perform(post("/api/v1/reviews/additional-funding/{reviewId}/reject", rejectedReview.getId())
                        .principal(manager)
                        .header("X-Correlation-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RejectReviewRequest("Increase not approved"))))
                .andExpect(status().isOk());

        assertNotNull(allocationRepository.findById(rejectedAllocation.getId()).orElseThrow());
    }

    private Budget createBudget(UUID projectId) {
        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(projectId);
        budget.setCurrency("USD");
        budget.setTotalAmount(new BigDecimal("5000.00"));
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        return budgetRepository.saveAndFlush(budget);
    }

    private Category createCategory(Budget budget, String name, String limit) {
        Instant now = Instant.now();
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName(name);
        category.setLimitAmount(new BigDecimal(limit));
        category.setArchived(false);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        return categoryRepository.saveAndFlush(category);
    }

    private Allocation createAllocation(Category category, UUID employeeId, String amount) {
        Instant now = Instant.now();
        Allocation allocation = new Allocation();
        allocation.setId(UUID.randomUUID());
        allocation.setOriginalRequestId(UUID.randomUUID());
        allocation.setEmployeeId(employeeId);
        allocation.setCategory(category);
        allocation.setApprovedAmount(new BigDecimal(amount));
        allocation.setAmountSpent(BigDecimal.ZERO);
        allocation.setStatus(AllocationStatus.ACTIVE);
        allocation.setDeadline(now.plusSeconds(3600));
        allocation.setCreatedAt(now);
        allocation.setUpdatedAt(now);
        return allocationRepository.saveAndFlush(allocation);
    }

    private static ExpenseSubmissionEvent submission(
            UUID requestId, UUID projectId, UUID employeeId, String amount
    ) {
        return new ExpenseSubmissionEvent(UUID.randomUUID(), ExpenseSubmissionIntakeService.SUBMISSION_EVENT_TYPE, 1,
                requestId, employeeId, projectId, "Equipment", "Needed for work", new BigDecimal(amount), "USD",
                UUID.randomUUID(), Instant.now());
    }

    private static ExpenseFinalAmountSubmittedEvent finalSubmission(
            Allocation allocation, UUID employeeId, UUID submissionId, String amount
    ) {
        return new ExpenseFinalAmountSubmittedEvent(UUID.randomUUID(),
                ExpenseAllocationIntakeService.FINAL_AMOUNT_SUBMITTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), submissionId, allocation.getId(), employeeId,
                new BigDecimal(amount), "USD", UUID.randomUUID(), Instant.now());
    }

    private static ExpenseAdditionalFundingRequestedEvent fundingRequest(
            Allocation allocation, UUID fundingRequestId, UUID employeeId, String amount
    ) {
        return new ExpenseAdditionalFundingRequestedEvent(UUID.randomUUID(),
                ExpenseAllocationIntakeService.ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), fundingRequestId, allocation.getId(), employeeId,
                new BigDecimal(amount), UUID.randomUUID(), Instant.now());
    }

    private static DecisionActorPrincipal manager(UUID projectId) {
        return new TestDecisionActorPrincipal(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(projectId));
    }

    private record TestDecisionActorPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }
}