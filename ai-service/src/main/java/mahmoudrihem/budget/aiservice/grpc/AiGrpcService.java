package mahmoudrihem.budget.aiservice.grpc;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import mahmoudrihem.budget.aiservice.service.CategoryRecommendationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AiGrpcService extends AiServiceGrpc.AiServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(AiGrpcService.class);
    private final CategoryRecommendationService recommendations;

    public AiGrpcService(CategoryRecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    @Override
    public void recommendCategory(CategoryRecommendationRequest request,
                                  StreamObserver<CategoryRecommendationResponse> observer) {
        try {
            var response = recommendations.recommend(request);
            observer.onNext(response);
            observer.onCompleted();
        } catch (IllegalArgumentException exception) {
            observer.onError(Status.INVALID_ARGUMENT.withDescription(exception.getMessage()).asRuntimeException());
        } catch (RuntimeException exception) {
            log.warn("Category recommendation failed: {}", exception.getClass().getSimpleName());
            observer.onError(Status.UNAVAILABLE.withDescription("Category provider unavailable or invalid response")
                    .asRuntimeException());
        }
    }
}
