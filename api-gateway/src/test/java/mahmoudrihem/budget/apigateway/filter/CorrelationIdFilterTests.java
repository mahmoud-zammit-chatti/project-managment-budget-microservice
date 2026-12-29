package mahmoudrihem.budget.apigateway.filter;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CorrelationIdFilterTests {

    private static final String HEADER = "X-Correlation-Id";
    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void preservesValidId() {
        String id = UUID.randomUUID().toString();
        var result = apply("/api/expenses", id);
        assertEquals(id, result.forwarded());
        assertEquals(id, result.returned());
    }

    @Test
    void generatesMissingId() {
        var result = apply("/api/expenses", null);
        assertEquals(result.forwarded(), UUID.fromString(result.forwarded()).toString());
        assertEquals(result.forwarded(), result.returned());
    }

    @Test
    void replacesInvalidId() {
        var result = apply("/api/v1/budgets", "invalid");
        assertNotEquals("invalid", result.forwarded());
        assertEquals(result.forwarded(), UUID.fromString(result.forwarded()).toString());
        assertEquals(result.forwarded(), result.returned());
    }

    @Test
    void leavesOtherPathsAlone() {
        var result = apply("/actuator/health", null);
        assertNull(result.forwarded());
        assertNull(result.returned());
    }

    private Result apply(String path, String id) {
        var request = MockServerHttpRequest.get(path);
        if (id != null) {
            request.header(HEADER, id);
        }
        var exchange = MockServerWebExchange.from(request);
        var forwarded = new AtomicReference<String>();
        filter.filter(exchange, next -> {
            forwarded.set(next.getRequest().getHeaders().getFirst(HEADER));
            return Mono.empty();
        }).block();
        return new Result(forwarded.get(), exchange.getResponse().getHeaders().getFirst(HEADER));
    }

    private record Result(String forwarded, String returned) {}
}
