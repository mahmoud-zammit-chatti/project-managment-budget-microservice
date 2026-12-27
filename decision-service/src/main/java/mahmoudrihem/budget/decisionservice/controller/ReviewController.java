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
import mahmoudrihem.budget.decisionservice.security.DecisionActorContextResolver;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingReviewView;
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

import java.util.List;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reviews")
@Tag(name = "Expense Reviews", description = "Inspect and decide pending Expense Service requests")
public class ReviewController {
    private final ReviewService reviewService;
    private final DecisionActorContextResolver actorContextResolver;

    public ReviewController(ReviewService reviewService, DecisionActorContextResolver actorContextResolver) {
        this.reviewService = reviewService;
        this.actorContextResolver = actorContextResolver;
    }

    @GetMapping
    @Operation(summary = "List pending expense reviews", description = "Lists pending initial requests in the caller's assigned projects, including each request title and employee-provided reason.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pending reviews returned", content = @Content(array = @ArraySchema(schema = @Schema(implementation = ReviewView.class)))),
            @ApiResponse(responseCode = "403", description = "Caller is not a project-assigned manager or administrator")
    })
    public ResponseEntity<List<ReviewView>> listPendingReviews(
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.listPendingReviews(actorContextResolver.resolve(principal, correlationId)));
    }

    @GetMapping("/{reviewId}")
    @Operation(summary = "Get a pending expense review", description = "Returns request title and employee-provided reason, IDs, amount, budget currency, and optional AI recommendation.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review returned", content = @Content(schema = @Schema(implementation = ReviewView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the review's project"),
            @ApiResponse(responseCode = "404", description = "Review not found")
    })
    public ResponseEntity<ReviewView> getPendingReview(
            @PathVariable UUID reviewId,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.getPendingReview(
                reviewId, actorContextResolver.resolve(principal, correlationId)));
    }

    @GetMapping("/final-spending")
    @Operation(summary = "List final-spending reviews", description = "Lists employee-submitted final amounts that await manager approval or rejection.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Final-spending reviews returned", content = @Content(array = @ArraySchema(schema = @Schema(implementation = FinalSpendingReviewView.class)))),
            @ApiResponse(responseCode = "403", description = "Caller is not a project-assigned manager or administrator")
    })
    public ResponseEntity<List<FinalSpendingReviewView>> listPendingFinalSpendingReviews(
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.listPendingFinalSpendingReviews(
                actorContextResolver.resolve(principal, correlationId)));
    }

    @GetMapping("/final-spending/{reviewId}")
    @Operation(summary = "Get a final-spending review", description = "Returns the submitted final amount and its allocation details for an assigned manager.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Final-spending review returned", content = @Content(schema = @Schema(implementation = FinalSpendingReviewView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the review's project"),
            @ApiResponse(responseCode = "404", description = "Final-spending review not found")
    })
    public ResponseEntity<FinalSpendingReviewView> getPendingFinalSpendingReview(
            @PathVariable UUID reviewId,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.getPendingFinalSpendingReview(
                reviewId, actorContextResolver.resolve(principal, correlationId)));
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
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.approve(
                reviewId, request, actorContextResolver.resolve(principal, correlationId)));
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
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.reject(
                reviewId, request, actorContextResolver.resolve(principal, correlationId)));
    }

    @PostMapping("/{reviewId}/approve-final-spending")
    @Operation(summary = "Approve final spending", description = "Approves the employee's submitted final amount, closes early when before the deadline, or marks the allocation expired after its deadline; only the unspent balance is released.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Final amount approved", content = @Content(schema = @Schema(implementation = FinalSpendingDecisionView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Final-spending review not found"),
            @ApiResponse(responseCode = "409", description = "Allocation is no longer open")
    })
    public ResponseEntity<FinalSpendingDecisionView> approveFinalSpending(
            @PathVariable UUID reviewId,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.approveFinalSpending(
                reviewId, actorContextResolver.resolve(principal, correlationId)));
    }

    @PostMapping("/{reviewId}/reject-final-spending")
    @Operation(summary = "Reject final spending", description = "Requires a reason; the allocation remains open and the employee can submit a corrected final amount.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Final amount rejected", content = @Content(schema = @Schema(implementation = FinalSpendingDecisionView.class))),
            @ApiResponse(responseCode = "400", description = "A rejection reason is required"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Final-spending review not found")
    })
    public ResponseEntity<FinalSpendingDecisionView> rejectFinalSpending(
            @PathVariable UUID reviewId,
            @Valid @RequestBody RejectReviewRequest request,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.rejectFinalSpending(
                reviewId, request, actorContextResolver.resolve(principal, correlationId)));
    }
}