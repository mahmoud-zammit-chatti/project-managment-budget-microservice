package mahmoudrihem.budget.decisionservice.ai;

import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class GrpcAiCategoryClient implements AiCategoryClient {
    private final AiServiceGrpc.AiServiceBlockingStub aiStub;
    private final CircuitBreaker circuitBreaker;
    private final Bulkhead bulkhead;
    private final long timeoutMillis;

    public GrpcAiCategoryClient(
            AiServiceGrpc.AiServiceBlockingStub aiStub,
            CircuitBreaker circuitBreaker,
            Bulkhead bulkhead,
            @Value("${decision-service.ai.grpc.timeout-ms}") long timeoutMillis
    ) {
        this.aiStub = aiStub;
        this.circuitBreaker = circuitBreaker;
        this.bulkhead = bulkhead;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public CategoryRecommendation recommendCategory(
            String idempotencyKey,
            UUID requestId,
            UUID projectId,
            UUID budgetId,
            String title,
            String reason,
            List<CategoryCandidate> categories
    ) {
        CategoryRecommendationRequest.Builder request = CategoryRecommendationRequest.newBuilder()
                .setRequestId(requestId.toString())
                .setProjectId(projectId.toString())
                .setBudgetId(budgetId.toString())
                .setTitle(title)
                .setReason(reason)
                .setIdempotencyKey(idempotencyKey);
        categories.forEach(category -> request.addCategories(
                mahmoudrihem.budget.ai.v1.CandidateCategory.newBuilder()
                        .setCategoryId(category.categoryId().toString())
                        .setName(category.name())
                        .build()
        ));

        return Bulkhead.decorateSupplier(bulkhead, CircuitBreaker.decorateSupplier(circuitBreaker, () -> {
            CategoryRecommendationResponse response = aiStub
                    .withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS)
                    .recommendCategory(request.build());
            return new CategoryRecommendation(
                    UUID.fromString(response.getCategoryId()),
                    response.getConfidence(),
                    response.getModelVersion(),
                    response.getExplanation()
            );
        })).get();
    }
}