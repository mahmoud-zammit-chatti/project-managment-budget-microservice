package mahmoudrihem.budget.decisionservice.ai;

import java.util.List;
import java.util.UUID;

public interface AiCategoryClient {
    CategoryRecommendation recommendCategory(
            String idempotencyKey,
            UUID requestId,
            UUID projectId,
            UUID budgetId,
            String title,
            String reason,
            List<CategoryCandidate> categories
    );
}