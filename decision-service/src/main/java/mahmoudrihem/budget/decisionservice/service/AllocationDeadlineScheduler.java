package mahmoudrihem.budget.decisionservice.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "decision-service.allocation.deadline.enabled", havingValue = "true", matchIfMissing = true)
public class AllocationDeadlineScheduler {
    private final AllocationDeadlineService deadlineService;

    public AllocationDeadlineScheduler(AllocationDeadlineService deadlineService) {
        this.deadlineService = deadlineService;
    }

    @Scheduled(fixedDelayString = "${decision-service.allocation.deadline.poll-interval-ms}")
    public void expireDueAllocations() {
        deadlineService.expireDueAllocations(Instant.now());
    }
}
