package mahmoudrihembaha.budget.expenseservice.outbox;

import org.springframework.data.domain.PageRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "outbox.publisher-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private final OutboxRepository repository;
    private final OutboxDeliveryWorker worker;
    private final Map<Destination, OutboxSender> senders = new EnumMap<>(Destination.class);

    public OutboxPublisher(OutboxRepository repository, OutboxDeliveryWorker worker, List<OutboxSender> adapters) {
        this.repository = repository;
        this.worker = worker;
        for (OutboxSender adapter : adapters) {
            if (senders.put(adapter.destination(), adapter) != null) {
                throw new IllegalStateException("Duplicate outbox destination: " + adapter.destination());
            }
        }
    }

    @Scheduled(fixedDelayString = "${outbox.poll-delay-ms:5000}")
    public void publish() {
        if (senders.isEmpty()) {
            return;
        }
        var ids = repository.findDueIds(DeliveryStatus.PENDING, Instant.now(),
            senders.containsKey(Destination.KAFKA), senders.containsKey(Destination.AUDIT), PageRequest.of(0, 50));
        for (var id : ids) {
            for (OutboxSender sender : senders.values()) {
                worker.deliver(id, sender);
            }
        }
    }
}

