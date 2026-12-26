package mahmoudrihembaha.budget.expenseservice.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@ConditionalOnProperty(name = "e2e.test-auth.enabled", havingValue = "true")
public class E2eTestIdentityFilter extends OncePerRequestFilter {
    private final String employeeToken;
    private final UUID employeeId;
    private final String managerToken;
    private final UUID managerId;

    public E2eTestIdentityFilter(
            @Value("${e2e.test-auth.employee-token}") String employeeToken,
            @Value("${e2e.test-auth.employee-id}") UUID employeeId,
            @Value("${e2e.test-auth.manager-token}") String managerToken,
            @Value("${e2e.test-auth.manager-id}") UUID managerId) {
        this.employeeToken = employeeToken;
        this.employeeId = employeeId;
        this.managerToken = managerToken;
        this.managerId = managerId;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        boolean employee = authorization != null && authorization.equals("Bearer " + employeeToken);
        boolean manager = authorization != null && authorization.equals("Bearer " + managerToken);
        if (!employee && !manager) {
            chain.doFilter(request, response);
            return;
        }
        UUID actorId = employee ? employeeId : managerId;
        String role = employee ? "EMPLOYEE" : "MANAGER";
        HttpServletRequest authenticated = new HttpServletRequestWrapper(request) {
            @Override public Principal getUserPrincipal() { return () -> actorId.toString(); }
            @Override public String getRemoteUser() { return actorId.toString(); }
            @Override public boolean isUserInRole(String candidate) { return role.equals(candidate); }
        };
        chain.doFilter(authenticated, response);
    }
}
