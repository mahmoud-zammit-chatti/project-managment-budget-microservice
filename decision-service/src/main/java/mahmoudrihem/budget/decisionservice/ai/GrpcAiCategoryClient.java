package mahmoudrihem.budget.decisionservice.ai;

import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class GrpcAiCategoryClient implements AiCategoryClient {
    private final AiServiceGrpc.AiServiceBlockingStub aiStub;
    private final long timeoutMillis;

    public GrpcAiCategoryClient(
            AiServiceGrpc.AiServiceBlockingStub aiStub,
            @Value("${decision-service.ai.grpc.timeout-ms}") long timeoutMillis
    ) {
        this.aiStub = aiStub;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public CategoryRecommendation recommendCategory(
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
                .setReason(reason);
        categories.forEach(category -> request.addCategories(
                mahmoudrihem.budget.ai.v1.CandidateCategory.newBuilder()
                        .setCategoryId(category.categoryId().toString())
                        .setName(category.name())
                        .build()
        ));

        CategoryRecommendationResponse response = aiStub
                .withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS)
                .recommendCategory(request.build());
        return new CategoryRecommendation(
                UUID.fromString(response.getCategoryId()),
                response.getConfidence(),
                response.getModelVersion(),
                response.getExplanation()
        );
    }
}