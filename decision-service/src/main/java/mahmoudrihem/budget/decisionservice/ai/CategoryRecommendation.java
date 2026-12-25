package mahmoudrihem.budget.decisionservice.ai;

import java.util.UUID;

public record CategoryRecommendation(UUID categoryId, double confidence, String modelVersion, String explanation) {
}