package mahmoudrihem.budget.decisionservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import mahmoudrihem.budget.decisionservice.service.CategoryService;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.CategoryView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReactivateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateCategoryRequest;
import org.springframework.http.ResponseEntity;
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
@Tag(name = "Categories", description = "Manage budget categories and their available limits")
public class CategoryController {
    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @PostMapping("/budgets/{budgetId}/categories")
    @Operation(summary = "Create a category", description = "Creates an active category using part of the project's unassigned budget.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Category created", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CategoryView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid category name or amount"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the project"),
            @ApiResponse(responseCode = "404", description = "Budget not found"),
            @ApiResponse(responseCode = "409", description = "Name is taken or category limits exceed the budget")
    })
    public ResponseEntity<CategoryView> createCategory(
            @PathVariable UUID budgetId,
            @Valid @RequestBody CreateCategoryRequest request,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        CategoryView category = categoryService.createCategory(budgetId, request, accessContext(actorId, role, assignedProjectIds, correlationId));
        return ResponseEntity.created(URI.create("/api/v1/categories/" + category.id())).body(category);
    }

    @GetMapping("/budgets/{budgetId}/categories")
    @Operation(summary = "List budget categories", description = "Returns active and archived categories so their history remains visible.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Categories returned", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = CategoryView.class)))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the project"),
            @ApiResponse(responseCode = "404", description = "Budget not found")
    })
    public ResponseEntity<List<CategoryView>> listCategories(
            @PathVariable UUID budgetId,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(categoryService.listCategories(budgetId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @GetMapping("/categories/{categoryId}")
    @Operation(summary = "Get a category", description = "Returns a category by its Decision Service UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Category returned", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CategoryView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the category's project"),
            @ApiResponse(responseCode = "404", description = "Category not found")
    })
    public ResponseEntity<CategoryView> getCategory(
            @Parameter(description = "Decision Service category UUID", required = true) @PathVariable UUID categoryId,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(categoryService.getCategory(categoryId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PutMapping("/categories/{categoryId}")
    @Operation(summary = "Update a category", description = "Changes the name and limit of an active category without reducing its limit below committed spending and reservations.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Category updated", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CategoryView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid category name or amount"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the category's project"),
            @ApiResponse(responseCode = "404", description = "Category not found"),
            @ApiResponse(responseCode = "409", description = "Category is archived, overcommitted, or limits exceed the budget")
    })
    public ResponseEntity<CategoryView> updateCategory(
            @PathVariable UUID categoryId,
            @Valid @RequestBody UpdateCategoryRequest request,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(categoryService.updateCategory(categoryId, request, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PostMapping("/categories/{categoryId}/archive")
    @Operation(summary = "Archive a category", description = "Archives only after related work is resolved and returns its unused limit to the unassigned project budget.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Category archived", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CategoryView.class))),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the category's project"),
            @ApiResponse(responseCode = "404", description = "Category not found"),
            @ApiResponse(responseCode = "409", description = "Category is already archived or has unresolved work")
    })
    public ResponseEntity<CategoryView> archiveCategory(
            @PathVariable UUID categoryId,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(categoryService.archiveCategory(categoryId, accessContext(actorId, role, assignedProjectIds, correlationId)));
    }

    @PostMapping("/categories/{categoryId}/reactivate")
    @Operation(summary = "Reactivate a category", description = "Adds a new amount from unassigned budget on top of the category's historical finalized spending.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Category reactivated", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CategoryView.class))),
            @ApiResponse(responseCode = "400", description = "Invalid amount"),
            @ApiResponse(responseCode = "403", description = "Caller is not assigned to the category's project"),
            @ApiResponse(responseCode = "404", description = "Category not found"),
            @ApiResponse(responseCode = "409", description = "Category is active or the budget has insufficient unassigned funds")
    })
    public ResponseEntity<CategoryView> reactivateCategory(
            @PathVariable UUID categoryId,
            @Valid @RequestBody ReactivateCategoryRequest request,
            @RequestHeader("X-Actor-Id") UUID actorId,
            @RequestHeader("X-Actor-Role") BudgetRole role,
            @RequestHeader(name = "X-Assigned-Project-Ids", required = false, defaultValue = "") String assignedProjectIds,
            @RequestHeader(name = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return ResponseEntity.ok(categoryService.reactivateCategory(categoryId, request, accessContext(actorId, role, assignedProjectIds, correlationId)));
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
