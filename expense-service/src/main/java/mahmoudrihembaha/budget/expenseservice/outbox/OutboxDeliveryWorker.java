package mahmoudrihembaha.budget.expenseservice.outbox;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class OutboxDeliveryWorker {

    private final OutboxRepository repository;
    private final int maxAttempts;

    public OutboxDeliveryWorker(OutboxRepository repository,
                                @Value("${outbox.max-attempts:10}") int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("outbox.max-attempts must be positive");
        }
        this.repository = repository;
        this.maxAttempts = maxAttempts;
    }

    @Transactional
    public void deliver(UUID eventId, OutboxSender sender) {
        repository.lockById(eventId).ifPresent(event -> {
            Destination destination = sender.destination();
            Instant now = Instant.now();
            if (!event.isDue(destination, now)) {
                return;
            }
            try {
                sender.send(event);
                event.acknowledge(destination);
            } catch (CallNotPermittedException | BulkheadFullException exception) {
                event.defer(destination, Instant.now().plusSeconds(5), exception.getClass().getSimpleName());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                event.recordFailure(destination, Instant.now(), maxAttempts, "Delivery interrupted");
            } catch (Exception exception) {
                event.recordFailure(destination, Instant.now(), maxAttempts, exception.getClass().getSimpleName());
            }
        });
    }

    // Invoke after an operator resolves the cause of a permanent failure.
    @Transactional
    public void replayFailed(UUID eventId, Destination destination) {
        repository.lockById(eventId).ifPresent(event -> event.resetFailed(destination, Instant.now()));
    }
}

