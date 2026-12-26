package mahmoudrihembaha.budget.expenseservice;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.errors.SerializationException;
import mahmoudrihembaha.budget.expenseservice.audit.AuditResilience;
import org.junit.jupiter.api.Test;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class AuditResilienceTests {

    @Test
    void retriesTransientFailuresOnly() {
        var resilience = resilience(1000, 2);
        var attempts = new AtomicInteger();
        String result = resilience.execute(() -> attempts.incrementAndGet() == 1
            ? CompletableFuture.failedFuture(new TimeoutException("Broker unavailable"))
            : CompletableFuture.completedFuture("ok"));
        assertThat(result).isEqualTo("ok");
        assertThat(attempts.get()).isEqualTo(2);

        attempts.set(0);
        assertThatThrownBy(() -> resilience.execute(() -> {
            attempts.incrementAndGet();
            return CompletableFuture.failedFuture(new SerializationException("Invalid message"));
        })).isInstanceOf(RuntimeException.class);
        assertThat(attempts.get()).isEqualTo(1);
    }

    @Test
    void opensAndRecoversCircuit() throws Exception {
        var resilience = resilience(1000, 1);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> resilience.execute(() ->
                CompletableFuture.failedFuture(new TimeoutException("Broker unavailable"))))
                .isInstanceOf(RuntimeException.class);
        }
        assertThat(resilience.state()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> resilience.execute(() -> CompletableFuture.completedFuture("no")))
            .isInstanceOf(CallNotPermittedException.class);

        Thread.sleep(150);
        assertThat(resilience.execute(() -> CompletableFuture.completedFuture("ok"))).isEqualTo("ok");
        assertThat(resilience.execute(() -> CompletableFuture.completedFuture("ok"))).isEqualTo("ok");
        assertThat(resilience.state()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void cancelsTimedOutFuture() {
        var resilience = resilience(50, 1);
        var future = new CompletableFuture<String>();
        assertThatThrownBy(() -> resilience.execute(() -> future)).isInstanceOf(RuntimeException.class);
        assertThat(future.isCancelled()).isTrue();
    }

    @Test
    void limitsConcurrentCalls() throws Exception {
        var resilience = resilience(5000, 1);
        var entered = new CountDownLatch(1);
        var result = new CompletableFuture<String>();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> resilience.execute(() -> {
                entered.countDown();
                return result;
            }));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(() -> resilience.execute(() -> CompletableFuture.completedFuture("second")))
                    .isInstanceOf(BulkheadFullException.class);
            } finally {
                result.complete("first");
            }
            assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo("first");
        }
    }

    private AuditResilience resilience(long timeoutMs, int attempts) {
        return new AuditResilience(timeoutMs, attempts, 10, 2, 2, 50, 100, 1);
    }
}
