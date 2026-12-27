package mahmoudrihem.budget.aiservice.service;

import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;

public interface CategoryProvider {
    CategoryRecommendationResponse recommend(CategoryRecommendationRequest request);
}
