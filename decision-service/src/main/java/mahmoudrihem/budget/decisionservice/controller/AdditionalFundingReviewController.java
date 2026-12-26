package mahmoudrihem.budget.decisionservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import mahmoudrihem.budget.decisionservice.service.AdditionalFundingReviewService;
import mahmoudrihem.budget.decisionservice.service.dto.AdditionalFundingDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.AdditionalFundingReviewView;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveAdditionalFundingRequest;
import mahmoudrihem.budget.decisionservice.security.DecisionActorContextResolver;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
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
@RequestMapping("/api/v1/reviews/additional-funding")
@Tag(name = "Additional Funding Reviews", description = "Review one-time funding increases for active allocations")
public class AdditionalFundingReviewController {
    private final AdditionalFundingReviewService reviewService;
    private final DecisionActorContextResolver actorContextResolver;

    public AdditionalFundingReviewController(AdditionalFundingReviewService reviewService,
                                             DecisionActorContextResolver actorContextResolver) {
        this.reviewService = reviewService;
        this.actorContextResolver = actorContextResolver;
    }

    @GetMapping
    @Operation(summary = "List pending additional-funding reviews", description = "Lists funding increases awaiting a decision in the caller's assigned projects.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pending funding reviews returned", content = @Content(array = @ArraySchema(schema = @Schema(implementation = AdditionalFundingReviewView.class)))),
            @ApiResponse(responseCode = "403", description = "Caller is not a project-assigned manager or administrator")
    })
    public ResponseEntity<List<AdditionalFundingReviewView>> list(
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.listPending(actorContextResolver.resolve(principal, correlationId)));
    }

    @GetMapping("/{reviewId}")
    @Operation(summary = "Get a pending additional-funding review", description = "Returns the increase, current allocation, category, and deadline for a manager decision.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Funding review returned", content = @Content(schema = @Schema(implementation = AdditionalFundingReviewView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the review's project"),
            @ApiResponse(responseCode = "404", description = "Funding review not found")
    })
    public ResponseEntity<AdditionalFundingReviewView> get(
            @PathVariable UUID reviewId,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.getPending(
                reviewId, actorContextResolver.resolve(principal, correlationId)));
    }

    @PostMapping("/{reviewId}/approve")
    @Operation(summary = "Approve additional funding", description = "Approves the full increase if category capacity is available and sets a new deadline later than the current deadline.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Increase approved", content = @Content(schema = @Schema(implementation = AdditionalFundingDecisionView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid extended deadline"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Funding review not found"),
            @ApiResponse(responseCode = "409", description = "Insufficient category capacity or allocation is no longer open")
    })
    public ResponseEntity<AdditionalFundingDecisionView> approve(
            @PathVariable UUID reviewId,
            @Valid @RequestBody ApproveAdditionalFundingRequest request,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.approve(
                reviewId, request, actorContextResolver.resolve(principal, correlationId)));
    }

    @PostMapping("/{reviewId}/reject")
    @Operation(summary = "Reject additional funding", description = "Rejects the full increase with a required reason and resumes the allocation's pre-deadline or final-amount workflow.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Increase rejected", content = @Content(schema = @Schema(implementation = AdditionalFundingDecisionView.class))),
            @ApiResponse(responseCode = "400", description = "A rejection reason is required"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned or attempted self-approval"),
            @ApiResponse(responseCode = "404", description = "Funding review not found")
    })
    public ResponseEntity<AdditionalFundingDecisionView> reject(
            @PathVariable UUID reviewId,
            @Valid @RequestBody RejectReviewRequest request,
            Principal principal,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(reviewService.reject(
                reviewId, request, actorContextResolver.resolve(principal, correlationId)));
    }
}