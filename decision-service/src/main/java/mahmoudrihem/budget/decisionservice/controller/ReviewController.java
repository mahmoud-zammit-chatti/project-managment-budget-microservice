package mahmoudrihem.budget.decisionservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import mahmoudrihem.budget.decisionservice.service.ReviewService;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewView;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/reviews")
@Tag(name = "Expense Reviews", description = "Inspect and decide pending Expense Service requests")
public class ReviewController {
    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    @Operation(summary = "List pending expense reviews", description = "Lists only pending initial requests in the caller's assigned projects. Expense title and reason remain in Expense Service.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pending reviews returned", content = @Content(array = @ArraySchema(schema = @Schema(implementation = ReviewView.class)))),
            @ApiResponse(responseCode = "403", description = "Caller is not a project-assigned manager or administrator")
    })
    public ResponseEntity<List<ReviewView>> listPendingReviews(
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.listPendingReviews(accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @GetMapping("/{reviewId}")
    @Operation(summary = "Get a pending expense review", description = "Returns request IDs, amount, budget currency, and optional AI recommendation; the manager makes the decision.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review returned", content = @Content(schema = @Schema(implementation = ReviewView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the review's project"),
            @ApiResponse(responseCode = "404", description = "Review not found")
    })
    public ResponseEntity<ReviewView> getPendingReview(
            @PathVariable UUID reviewId,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.getPendingReview(
                reviewId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PostMapping("/{reviewId}/approve")
    @Operation(summary = "Approve a pending expense request", description = "Approves the full requested amount, selects an active category, sets a future allocation deadline, and atomically creates an Allocation and Expense decision event.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Request approved and allocation created", content = @Content(schema = @Schema(implementation = ReviewDecisionView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid category or deadline"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Review or category not found"),
            @ApiResponse(responseCode = "409", description = "Category is unavailable or has insufficient capacity")
    })
    public ResponseEntity<ReviewDecisionView> approve(
            @PathVariable UUID reviewId,
            @Valid @RequestBody ApproveReviewRequest request,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.approve(
                reviewId, request, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PostMapping("/{reviewId}/reject")
    @Operation(summary = "Reject a pending expense request", description = "Rejects the request with a required reason and atomically publishes the outcome before removing the temporary review.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Request rejected", content = @Content(schema = @Schema(implementation = ReviewDecisionView.class))),
            @ApiResponse(responseCode = "400", description = "A rejection reason is required"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Review not found")
    })
    public ResponseEntity<ReviewDecisionView> reject(
            @PathVariable UUID reviewId,
            @Valid @RequestBody RejectReviewRequest request,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.reject(
                reviewId, request, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    private static BudgetAccessContext accessContext(UUID actorId, BudgetRole role, String assignedProjectIds, UUID correlationId) {
        Set<UUID> projectIds = Arrays.stream(assignedProjectIds.split(","))
                .map(String::strip)
                .filter(id -> !id.isEmpty())
                .map(UUID::fromString)
                .collect(Collectors.toUnmodifiableSet());
        return new BudgetAccessContext(actorId, role, projectIds, correlationId);
    }
}
