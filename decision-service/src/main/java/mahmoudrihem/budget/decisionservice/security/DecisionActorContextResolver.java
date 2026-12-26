package mahmoudrihem.budget.decisionservice.security;

import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.UUID;

@Component
public class DecisionActorContextResolver {
    public BudgetAccessContext resolve(Principal principal, UUID correlationId) {
        if (!(principal instanceof DecisionActorPrincipal actor)
                || actor.actorId() == null || actor.role() == null || actor.assignedProjectIds() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "An authenticated Decision actor with trusted role and project assignments is required");
        }
        UUID resolvedCorrelationId = correlationId == null ? UUID.randomUUID() : correlationId;
        return new BudgetAccessContext(actor.actorId(), actor.role(), actor.assignedProjectIds(), resolvedCorrelationId);
    }
}
