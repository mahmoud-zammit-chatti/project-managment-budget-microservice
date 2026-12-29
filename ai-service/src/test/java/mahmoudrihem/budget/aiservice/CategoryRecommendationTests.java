package mahmoudrihem.budget.aiservice;

import io.grpc.ServerBuilder;
import io.grpc.StatusRuntimeException;
import io.grpc.ManagedChannelBuilder;
import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import mahmoudrihem.budget.ai.v1.CandidateCategory;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import mahmoudrihem.budget.aiservice.entity.CategoryClassificationEntity;
import mahmoudrihem.budget.aiservice.grpc.AiGrpcService;
import mahmoudrihem.budget.aiservice.repository.CategoryClassificationRepository;
import mahmoudrihem.budget.aiservice.service.CategoryRecommendationService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryRecommendationTests {
    private static final String ID = "11111111-1111-4111-8111-111111111111";
    private static final String CATEGORY = "22222222-2222-4222-8222-222222222222";

    private CategoryRecommendationRequest request() {
        return CategoryRecommendationRequest.newBuilder().setRequestId(ID).setProjectId(ID).setBudgetId(ID)
                .setTitle("Formation").setReason("Conférence").setIdempotencyKey(ID)
                .addCategories(CandidateCategory.newBuilder().setCategoryId(CATEGORY).setName("Formation")).build();
    }

    private CategoryRecommendationResponse response() {
        return CategoryRecommendationResponse.newBuilder().setCategoryId(CATEGORY).setConfidence(0.9)
                .setModelVersion("test-model").setExplanation("Formation adaptée.").build();
    }

    private CategoryClassificationRepository repository() {
        var repository = mock(CategoryClassificationRepository.class);
        when(repository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        return repository;
    }

    @Test
    void validatesAndCachesSuccessfulRecommendations() {
        var calls = new AtomicInteger();
        var repository = repository();
        var service = new CategoryRecommendationService(request -> {
            calls.incrementAndGet();
            return response();
        }, repository);
        assertThat(service.recommend(request())).isEqualTo(response());
        assertThat(service.recommend(request())).isEqualTo(response());
        assertThat(calls.get()).isEqualTo(1);
        verify(repository, times(1)).save(any(CategoryClassificationEntity.class));
        assertThatThrownBy(() -> service.recommend(request().toBuilder().setTitle("Autre").build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reusesPersistedClassificationAfterRestart() {
        var request = request();
        var stored = new CategoryClassificationEntity(
                java.util.UUID.fromString(request.getRequestId()), java.util.UUID.fromString(request.getProjectId()),
                java.util.UUID.fromString(request.getBudgetId()), request.getIdempotencyKey(), request.getTitle(),
                request.getReason(), request.toByteArray(), java.util.UUID.fromString(CATEGORY), 0.9,
                "test-model", "Formation adaptée.", Instant.now());
        var repository = mock(CategoryClassificationRepository.class);
        when(repository.findByIdempotencyKey(request.getIdempotencyKey())).thenReturn(Optional.of(stored));
        var calls = new AtomicInteger();
        var service = new CategoryRecommendationService(ignored -> {
            calls.incrementAndGet();
            return response();
        }, repository);

        assertThat(service.recommend(request)).isEqualTo(response());
        assertThat(calls.get()).isZero();
    }

    @Test
    void rejectsUnknownCategoryAndInvalidRequests() {
        var service = new CategoryRecommendationService(
                request -> response().toBuilder().setCategoryId(ID).build(), repository());
        assertThatThrownBy(() -> service.recommend(request())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.recommend(CategoryRecommendationRequest.getDefaultInstance()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void identifiesMissingUuidFields() {
        var service = new CategoryRecommendationService(request -> response(), repository());
        assertThatThrownBy(() -> service.recommend(request().toBuilder().clearProjectId().build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("projectId")
                .hasMessageContaining("empty");
        assertThatThrownBy(() -> service.recommend(request().toBuilder()
                .setCategories(0, CandidateCategory.newBuilder().setName("Formation").build()).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("categories[0].categoryId");
    }

    @Test
    void servesDecisionGrpcContract() throws Exception {
        var service = new CategoryRecommendationService(request -> response(), repository());
        var server = ServerBuilder.forPort(0).addService(new AiGrpcService(service)).build().start();
        var channel = ManagedChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
        try {
            var client = AiServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
            assertThat(client.recommendCategory(request())).isEqualTo(response());
            assertThatThrownBy(() -> client.recommendCategory(CategoryRecommendationRequest.getDefaultInstance()))
                    .isInstanceOf(StatusRuntimeException.class);
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }
    }
}
