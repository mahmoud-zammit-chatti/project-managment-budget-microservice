package mahmoudrihem.budget.aiservice.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import mahmoudrihem.budget.ai.v1.CandidateCategory;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.aiservice.service.CategoryRecommendationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/test")
@ConditionalOnProperty(name = "ai.manual-http.enabled", havingValue = "true")
@Tag(name = "Manual AI tests", description = "Local HTTP adapter for the Decision gRPC contract")
public class ManualRecommendationController {
    private final CategoryRecommendationService service;

    public ManualRecommendationController(CategoryRecommendationService service) {
        this.service = service;
    }

    public record Candidate(@JsonProperty("category_id") @NotBlank String categoryId, @NotBlank String name) {}
    public record Request(@JsonProperty("request_id") @NotBlank String requestId,
                          @JsonProperty("project_id") @NotBlank String projectId,
                          @JsonProperty("budget_id") @NotBlank String budgetId,
                          @NotBlank String title, @NotBlank String reason,
                          @NotEmpty List<@Valid Candidate> categories,
                          @JsonProperty("idempotency_key") @NotBlank String idempotencyKey) {}
    public record Response(@JsonProperty("category_id") String categoryId, double confidence,
                           @JsonProperty("model_version") String modelVersion, String explanation) {}

    @PostMapping("/recommend-category")
    @Operation(summary = "Test category recommendation", description = "Uses the same validation and model as the Decision gRPC call.")
    public Response recommend(@Valid @RequestBody Request request) {
        var builder = CategoryRecommendationRequest.newBuilder().setRequestId(request.requestId())
                .setProjectId(request.projectId()).setBudgetId(request.budgetId())
                .setTitle(request.title()).setReason(request.reason()).setIdempotencyKey(request.idempotencyKey());
        request.categories().forEach(c -> builder.addCategories(CandidateCategory.newBuilder()
                .setCategoryId(c.categoryId()).setName(c.name()).build()));
        try {
            var result = service.recommend(builder.build());
            return new Response(result.getCategoryId(), result.getConfidence(), result.getModelVersion(), result.getExplanation());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Category provider unavailable");
        }
    }
}
