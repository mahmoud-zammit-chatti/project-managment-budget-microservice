package mahmoudrihem.budget.decisionservice.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@ConditionalOnProperty(name = "e2e.test-auth.enabled", havingValue = "true")
public class E2eTestIdentityFilter extends OncePerRequestFilter {
    private final String managerToken;
    private final UUID managerId;
    private final UUID projectId;
    private final String employeeToken;
    private final UUID employeeId;

    public E2eTestIdentityFilter(
            @Value("${e2e.test-auth.manager-token}") String managerToken,
            @Value("${e2e.test-auth.manager-id}") UUID managerId,
            @Value("${e2e.test-auth.project-id}") UUID projectId,
            @Value("${e2e.test-auth.employee-token}") String employeeToken,
            @Value("${e2e.test-auth.employee-id}") UUID employeeId) {
        this.managerToken = managerToken;
        this.managerId = managerId;
        this.projectId = projectId;
        this.employeeToken = employeeToken;
        this.employeeId = employeeId;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        DecisionActorPrincipal actor = null;
        if (authorization != null && authorization.equals("Bearer " + managerToken)) {
            actor = new TestPrincipal(managerId, BudgetRole.PROJECT_MANAGER, Set.of(projectId));
        } else if (authorization != null && authorization.equals("Bearer " + employeeToken)) {
            actor = new TestPrincipal(employeeId, BudgetRole.EMPLOYEE, Set.of(projectId));
        }
        if (actor == null) {
            chain.doFilter(request, response);
            return;
        }
        DecisionActorPrincipal authenticatedActor = actor;
        HttpServletRequest authenticated = new HttpServletRequestWrapper(request) {
            @Override public java.security.Principal getUserPrincipal() { return authenticatedActor; }
            @Override public String getRemoteUser() { return authenticatedActor.getName(); }
        };
        chain.doFilter(authenticated, response);
    }

    private record TestPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }
}
