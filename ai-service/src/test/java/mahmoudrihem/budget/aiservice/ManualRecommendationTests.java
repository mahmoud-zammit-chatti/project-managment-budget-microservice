package mahmoudrihem.budget.aiservice;

import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import mahmoudrihem.budget.aiservice.controller.ManualRecommendationController;
import mahmoudrihem.budget.aiservice.repository.CategoryClassificationRepository;
import mahmoudrihem.budget.aiservice.service.CategoryRecommendationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;

class ManualRecommendationTests {
    @Test
    void acceptsTheSameFieldsAsTheGrpcContract() throws Exception {
        var category = "22222222-2222-4222-8222-222222222222";
        var service = new CategoryRecommendationService(request -> CategoryRecommendationResponse.newBuilder()
                .setCategoryId(category).setConfidence(0.9).setModelVersion("test")
                .setExplanation("Formation adaptée.").build(), mock(CategoryClassificationRepository.class));
        var mvc = MockMvcBuilders.standaloneSetup(new ManualRecommendationController(service)).build();
        mvc.perform(post("/test/recommend-category").contentType(MediaType.APPLICATION_JSON).content("""
                {
                  "request_id": "11111111-1111-4111-8111-111111111111",
                  "project_id": "11111111-1111-4111-8111-111111111111",
                  "budget_id": "11111111-1111-4111-8111-111111111111",
                  "title": "Formation", "reason": "Conférence",
                  "categories": [{"category_id": "22222222-2222-4222-8222-222222222222", "name": "Formation"}],
                  "idempotency_key": "11111111-1111-4111-8111-111111111111"
                }
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.category_id").value(category))
                .andExpect(jsonPath("$.model_version").value("test"));
    }
}
