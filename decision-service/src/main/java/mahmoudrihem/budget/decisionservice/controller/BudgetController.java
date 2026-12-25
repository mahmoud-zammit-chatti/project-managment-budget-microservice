package mahmoudrihem.budget.decisionservice.controller;

import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import mahmoudrihem.budget.decisionservice.service.BudgetService;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateBudgetRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Budgets", description = "Create, inspect, update, and delete project budgets")
public class BudgetController {
    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @PostMapping("/budgets")
    @Operation(summary = "Create a project budget", description = "Creates the project's budget using its fixed currency and total amount.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Budget created", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetApiExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the project"),
            @ApiResponse(responseCode = "409", description = "The project already has a budget")
    })
    public ResponseEntity<BudgetView> createBudget(
            @Valid @RequestBody CreateBudgetRequest request,
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        BudgetView budget = budgetService.createBudget(request, accessContext(actorId, role, assignedProjectIds, correlationId));
        return ResponseEntity.created(URI.create("/api/v1/budgets/" + budget.id())).body(budget);
    }

    @GetMapping("/budgets")
    @Operation(summary = "List assigned project budgets", description = "Returns budgets for projects assigned to the caller, or an empty list when no projects are assigned.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Budgets returned", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = BudgetView.class)))),
            @ApiResponse(responseCode = "400", description = "Invalid caller headers"),
            @ApiResponse(responseCode = "403", description = "Caller does not have a budget-management role")
    })
    public ResponseEntity<List<BudgetView>> listBudgets(
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(budgetService.listBudgets(accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @GetMapping("/budgets/{budgetId}")
    @Operation(summary = "Get a budget", description = "Returns a budget by its Decision Service UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Budget returned", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid identifier or caller headers"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the budget's project"),
            @ApiResponse(responseCode = "404", description = "Budget not found")
    })
    public ResponseEntity<BudgetView> getBudget(
            @Parameter(description = "Decision Service budget UUID", required = true)
            @PathVariable UUID budgetId,
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(budgetService.getBudget(
                budgetId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @GetMapping("/projects/{projectId}/budget")
    @Operation(summary = "Get a project's budget", description = "Returns the budget associated with the supplied external project UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Budget returned", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid identifier or caller headers"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the project"),
            @ApiResponse(responseCode = "404", description = "Project budget not found")
    })
    public ResponseEntity<BudgetView> getBudgetForProject(
            @Parameter(description = "External project UUID", required = true)
            @PathVariable UUID projectId,
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(budgetService.getBudgetForProject(
                projectId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PutMapping("/budgets/{budgetId}")
    @Operation(summary = "Update a budget total", description = "Updates only the total amount; project and currency cannot be changed, and the total cannot fall below category limits.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Budget updated", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content(mediaType = "application/json", schema = @Schema(implementation = BudgetApiExceptionHandler.ApiError.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the budget's project"),
            @ApiResponse(responseCode = "404", description = "Budget not found"),
            @ApiResponse(responseCode = "409", description = "Total is below the sum of category limits")
    })
    public ResponseEntity<BudgetView> updateBudget(
            @Parameter(description = "Decision Service budget UUID", required = true)
            @PathVariable UUID budgetId,
            @Valid @RequestBody UpdateBudgetRequest request,
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(budgetService.updateBudget(
                budgetId, request, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @DeleteMapping("/budgets/{budgetId}")
    @Operation(summary = "Delete an empty budget", description = "Hard-deletes a budget only when it has no dependent categories or review records.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Budget deleted"),
            @ApiResponse(responseCode = "400", description = "Invalid identifier or caller headers"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the budget's project"),
            @ApiResponse(responseCode = "404", description = "Budget not found"),
            @ApiResponse(responseCode = "409", description = "Budget has dependent records and cannot be deleted")
    })
    public ResponseEntity<Void> deleteBudget(
            @Parameter(description = "Decision Service budget UUID", required = true)
            @PathVariable UUID budgetId,
            @Parameter(description = "Test caller's UUID; production identity is supplied by the identity service", required = true)
            @RequestHeader("X-Actor-Id") UUID actorId,
            @Parameter(description = "Test caller's role", required = true)
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @Parameter(description = "Comma-separated project UUIDs assigned to the test caller")
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @Parameter(description = "Optional request correlation UUID")
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        budgetService.deleteBudget(budgetId, accessContext(actorId, role, assignedProjectIds, correlationId));
        return ResponseEntity.noContent().build();
    }

    private static BudgetAccessContext accessContext(
            UUID actorId,
            BudgetRole role,
            String assignedProjectIds,
            UUID correlationId
    ) {
        Set<UUID> projectIds = Arrays.stream(assignedProjectIds.split(","))
                .map(String::strip)
                .filter(id -> !id.isEmpty())
                .map(UUID::fromString)
                .collect(Collectors.toUnmodifiableSet());
        return new BudgetAccessContext(actorId, role, projectIds, correlationId);
    }
}