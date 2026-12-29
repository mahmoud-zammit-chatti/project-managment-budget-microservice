package mahmoudrihem.budget.apigateway.filter;

import java.util.UUID;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter implements WebFilter {

    private static final String HEADER = "X-Correlation-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!exchange.getRequest().getPath().value().startsWith("/api/")) {
            return chain.filter(exchange);
        }

        String id = correlationId(exchange.getRequest().getHeaders().getFirst(HEADER));
        var request = exchange.getRequest().mutate().headers(headers -> headers.set(HEADER, id)).build();
        exchange.getResponse().getHeaders().set(HEADER, id);
        return chain.filter(exchange.mutate().request(request).build());
    }

    private static String correlationId(String supplied) {
        if (supplied != null) {
            try {
                if (UUID.fromString(supplied).toString().equalsIgnoreCase(supplied)) {
                    return supplied;
                }
            } catch (IllegalArgumentException ignored) {
                // Replace malformed IDs with a new UUID.
            }
        }
        return UUID.randomUUID().toString();
    }
}
