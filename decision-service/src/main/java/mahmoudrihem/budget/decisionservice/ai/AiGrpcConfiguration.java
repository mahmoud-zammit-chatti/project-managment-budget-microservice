package mahmoudrihem.budget.decisionservice.ai;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class AiGrpcConfiguration {
    @Bean(destroyMethod = "shutdown")
    ManagedChannel aiManagedChannel(
            @Value("${decision-service.ai.grpc.host}") String host,
            @Value("${decision-service.ai.grpc.port}") int port,
            @Value("${decision-service.ai.grpc.plaintext}") boolean plaintext
    ) {
        ManagedChannelBuilder<?> builder = ManagedChannelBuilder.forAddress(host, port);
        if (plaintext) {
            builder.usePlaintext();
        }
        return builder.build();
    }

    @Bean
    AiServiceGrpc.AiServiceBlockingStub aiServiceBlockingStub(ManagedChannel aiManagedChannel) {
        return AiServiceGrpc.newBlockingStub(aiManagedChannel);
    }

    @Bean
    CircuitBreaker aiCategoryCircuitBreaker(
            @Value("${decision-service.ai.grpc.circuit-breaker.window-size:10}") int windowSize,
            @Value("${decision-service.ai.grpc.circuit-breaker.minimum-calls:5}") int minimumCalls,
            @Value("${decision-service.ai.grpc.circuit-breaker.failure-rate:50}") float failureRate,
            @Value("${decision-service.ai.grpc.circuit-breaker.open-duration-ms:30000}") long openDurationMs
    ) {
        if (windowSize < 2 || minimumCalls < 1 || minimumCalls > windowSize
                || failureRate <= 0 || failureRate > 100 || openDurationMs < 1) {
            throw new IllegalArgumentException("Invalid AI circuit-breaker configuration");
        }
        return CircuitBreaker.of("ai-category", CircuitBreakerConfig.custom()
                .slidingWindowSize(windowSize)
                .minimumNumberOfCalls(minimumCalls)
                .failureRateThreshold(failureRate)
                .waitDurationInOpenState(Duration.ofMillis(openDurationMs))
                .permittedNumberOfCallsInHalfOpenState(1)
                .build());
    }

    @Bean
    Bulkhead aiCategoryBulkhead(
            @Value("${decision-service.ai.grpc.bulkhead.max-concurrent-calls:2}") int maxConcurrentCalls
    ) {
        if (maxConcurrentCalls < 1) {
            throw new IllegalArgumentException("Invalid AI bulkhead configuration");
        }
        return Bulkhead.of("ai-category", BulkheadConfig.custom()
                .maxConcurrentCalls(maxConcurrentCalls)
                .maxWaitDuration(Duration.ZERO)
                .build());
    }
}