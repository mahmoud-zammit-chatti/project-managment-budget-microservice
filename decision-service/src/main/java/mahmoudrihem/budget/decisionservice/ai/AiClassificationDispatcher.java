package mahmoudrihem.budget.decisionservice.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AiClassificationDispatcher {
    private static final Logger logger = LoggerFactory.getLogger(AiClassificationDispatcher.class);

    private final AiClassificationWorkService workService;
    private final AiCategoryClient aiCategoryClient;

    public AiClassificationDispatcher(AiClassificationWorkService workService, AiCategoryClient aiCategoryClient) {
        this.workService = workService;
        this.aiCategoryClient = aiCategoryClient;
    }

    public void dispatchDueBatch() {
        for (AiClassificationWorkService.ClassificationTask task : workService.claimDueBatch()) {
            CategoryRecommendation recommendation;
            try {
                recommendation = aiCategoryClient.recommendCategory(
                        task.idempotencyKey(), task.requestId(), task.projectId(), task.budgetId(),
                        task.title(), task.reason(), task.categories());
            } catch (RuntimeException exception) {
                workService.recordFailure(task.workId(), exception);
                logger.warn("AI classification failed for request {}; durable retry was recorded", task.requestId(), exception);
                continue;
            }
            workService.complete(task.workId(), recommendation);
        }
    }
}
