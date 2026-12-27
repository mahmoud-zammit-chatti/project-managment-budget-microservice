package mahmoudrihem.budget.aiservice.service;

import mahmoudrihem.budget.ai.v1.CategoryRecommendationRequest;
import mahmoudrihem.budget.ai.v1.CategoryRecommendationResponse;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Service
public class CategoryRecommendationService {
    private final CategoryProvider provider;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public CategoryRecommendationService(CategoryProvider provider) {
        this.provider = provider;
    }

    private record Entry(CategoryRecommendationRequest request,
                         CompletableFuture<CategoryRecommendationResponse> result, Instant createdAt) {}

    public CategoryRecommendationResponse recommend(CategoryRecommendationRequest request) {
        validate(request);
        Entry entry;
        boolean owner = false;
        synchronized (entries) {
            entries.entrySet().removeIf(e -> e.getValue().result().isDone()
                    && e.getValue().createdAt().isBefore(Instant.now().minusSeconds(3600)));
            entry = entries.get(request.getIdempotencyKey());
            if (entry != null && !entry.request().equals(request)) {
                throw new IllegalArgumentException("Idempotency key was used for a different request");
            }
            if (entry == null) {
                if (entries.size() >= 1024) {
                    entries.entrySet().removeIf(e -> e.getValue().result().isDone());
                }
                if (entries.size() >= 1024) {
                    throw new IllegalStateException("Too many concurrent recommendations");
                }
                entry = new Entry(request, new CompletableFuture<>(), Instant.now());
                entries.put(request.getIdempotencyKey(), entry);
                owner = true;
            }
        }
        if (owner) {
            try {
                var response = provider.recommend(request);
                boolean candidate = request.getCategoriesList().stream()
                        .anyMatch(c -> c.getCategoryId().equals(response.getCategoryId()));
                if (!candidate || !Double.isFinite(response.getConfidence())
                        || response.getConfidence() < 0 || response.getConfidence() > 1
                        || response.getModelVersion().isBlank() || response.getExplanation().isBlank()) {
                    throw new IllegalStateException("Model returned an invalid recommendation");
                }
                entry.result().complete(response);
            } catch (RuntimeException exception) {
                entry.result().completeExceptionally(exception);
                synchronized (entries) {
                    entries.remove(request.getIdempotencyKey(), entry);
                }
            }
        }
        try {
            return entry.result().join();
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw exception;
        }
    }

    private void validate(CategoryRecommendationRequest request) {
        requireUuid(request.getRequestId(), "requestId");
        requireUuid(request.getProjectId(), "projectId");
        requireUuid(request.getBudgetId(), "budgetId");
        if (request.getTitle().isBlank() || request.getReason().isBlank()
                || request.getIdempotencyKey().isBlank() || request.getTitle().length() > 200
                || request.getReason().length() > 2000 || request.getCategoriesCount() == 0
                || request.getCategoriesCount() > 200) {
            throw new IllegalArgumentException("Invalid title, reason, key or category list");
        }
        var ids = new HashSet<UUID>();
        for (int i = 0; i < request.getCategoriesCount(); i++) {
            var category = request.getCategories(i);
            if (!ids.add(requireUuid(category.getCategoryId(), "categories[" + i + "].categoryId"))
                    || category.getName().isBlank()) {
                throw new IllegalArgumentException("Categories must have distinct IDs and names");
            }
        }
    }

    private UUID requireUuid(String value, String field) {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) {
                throw new IllegalArgumentException();
            }
            return id;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(field + " must be a UUID; "
                    + (value.isBlank() ? "field was empty" : "expected 8-4-4-4-12 hexadecimal characters"));
        }
    }
}
