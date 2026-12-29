package mahmoudrihem.budget.apigateway.filter;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayAccessFilter implements WebFilter {
    private final String employeeToken;
    private final String managerToken;
    private final Map<String, Bucket> buckets = new LinkedHashMap<>(128, 0.75f, true);

    public GatewayAccessFilter(
            @Value("${gateway.demo-auth.employee-token:codex-e2e-employee-20261226}") String employeeToken,
            @Value("${gateway.demo-auth.manager-token:codex-e2e-manager-20261226}") String managerToken) {
        if (employeeToken.isBlank() || managerToken.isBlank() || employeeToken.equals(managerToken)
                || employeeToken.chars().anyMatch(Character::isWhitespace)
                || managerToken.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Demo tokens must be distinct and contain no whitespace");
        }
        this.employeeToken = employeeToken;
        this.managerToken = managerToken;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/api/")) return chain.filter(exchange);
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : "";
        String identity = matches(token, employeeToken) ? "employee" : matches(token, managerToken) ? "manager" : null;
        boolean read = exchange.getRequest().getMethod().name().equals("GET") || exchange.getRequest().getMethod().name().equals("HEAD");
        String key = identity == null ? "invalid:" + remoteAddress(exchange) : identity + (read ? ":read" : ":write");
        int limit = identity == null ? 30 : read ? 60 : 20;
        int retry = acquire(key, limit);
        if (retry > 0) {
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, Integer.toString(retry));
            return exchange.getResponse().setComplete();
        }
        if (identity == null) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange);
    }

    private static boolean matches(String supplied, String expected) {
        return MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    private static String remoteAddress(ServerWebExchange exchange) {
        InetSocketAddress address = exchange.getRequest().getRemoteAddress();
        return address == null ? "unknown" : address.getHostString();
    }

    private synchronized int acquire(String key, int limit) {
        long now = System.nanoTime();
        Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket(limit, now));
        if (buckets.size() > 10000) buckets.remove(buckets.keySet().iterator().next());
        bucket.tokens = Math.min(limit, bucket.tokens + Math.max(0, now - bucket.last) / 60_000_000_000.0 * limit);
        bucket.last = now;
        if (bucket.tokens >= 1) {
            bucket.tokens -= 1;
            return 0;
        }
        return Math.max(1, (int) Math.ceil((1 - bucket.tokens) * 60 / limit));
    }

    private static final class Bucket {
        private double tokens;
        private long last;
        private Bucket(int tokens, long last) { this.tokens = tokens; this.last = last; }
    }
}
