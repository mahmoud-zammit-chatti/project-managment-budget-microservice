package mahmoudrihembaha.budget.expenseservice.grpc;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Component
public class AuditResilience {

    private static final Logger log = LoggerFactory.getLogger(AuditResilience.class);

    private final TimeLimiter timeout;
    private final Retry retry;
    private final CircuitBreaker breaker;
    private final Bulkhead bulkhead;

    public AuditResilience(
        @Value("${audit.grpc.deadline-ms:3000}") long deadlineMs,
        @Value("${audit.resilience.max-attempts:2}") int maxAttempts,
        @Value("${audit.resilience.retry-delay-ms:200}") long retryDelayMs,
        @Value("${audit.resilience.window-size:10}") int windowSize,
        @Value("${audit.resilience.minimum-calls:5}") int minimumCalls,
        @Value("${audit.resilience.failure-rate:50}") float failureRate,
        @Value("${audit.resilience.open-duration-ms:30000}") long openDurationMs,
        @Value("${audit.resilience.max-concurrent:4}") int maxConcurrent
    ) {
        if (deadlineMs < 1 || maxAttempts < 1 || retryDelayMs < 1 || windowSize < 2
            || minimumCalls < 1 || minimumCalls > windowSize || failureRate <= 0 || failureRate > 100
            || openDurationMs < 1 || maxConcurrent < 1) {
            throw new IllegalArgumentException("Invalid Audit resilience configuration");
        }
        timeout = TimeLimiter.of("audit", TimeLimiterConfig.custom()
            .timeoutDuration(Duration.ofMillis(deadlineMs)).cancelRunningFuture(true).build());
        retry = Retry.of("audit", RetryConfig.custom()
            .maxAttempts(maxAttempts).waitDuration(Duration.ofMillis(retryDelayMs))
            .retryOnException(AuditResilience::isTransient).build());
        breaker = CircuitBreaker.of("audit", CircuitBreakerConfig.custom()
            .slidingWindowSize(windowSize).minimumNumberOfCalls(minimumCalls)
            .failureRateThreshold(failureRate)
            .waitDurationInOpenState(Duration.ofMillis(openDurationMs))
            .permittedNumberOfCallsInHalfOpenState(2)
            .ignoreException(error -> !isTransient(error)).build());
        bulkhead = Bulkhead.of("audit", BulkheadConfig.custom()
            .maxConcurrentCalls(maxConcurrent).maxWaitDuration(Duration.ZERO).build());
        breaker.getEventPublisher().onStateTransition(event ->
            log.info("Audit circuit breaker: {}", event.getStateTransition()));
    }

    public static AuditResilience defaults(long deadlineMs) {
        return new AuditResilience(deadlineMs, 2, 200, 10, 5, 50, 30000, 4);
    }

    public <T> T execute(Supplier<Future<T>> call) {
        // The breaker counts complete operations after their short retries.
        Callable<T> limited = TimeLimiter.decorateFutureSupplier(timeout, call);
        Callable<T> retried = Retry.decorateCallable(retry, limited);
        Callable<T> guarded = CircuitBreaker.decorateCallable(breaker, retried);
        Callable<T> bounded = Bulkhead.decorateCallable(bulkhead, guarded);
        try {
            return bounded.call();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Audit call interrupted", exception);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Audit call failed", exception);
        }
    }

    public CircuitBreaker.State state() {
        return breaker.getState();
    }

    private static boolean isTransient(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TimeoutException) {
                return true;
            }
            Status.Code code = Status.fromThrowable(cause).getCode();
            if (code == Status.Code.UNAVAILABLE || code == Status.Code.DEADLINE_EXCEEDED
                || code == Status.Code.RESOURCE_EXHAUSTED || code == Status.Code.ABORTED) {
                return true;
            }
        }
        return false;
    }
}
