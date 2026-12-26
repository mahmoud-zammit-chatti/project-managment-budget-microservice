package mahmoudrihem.budget.decisionservice.security;

import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

public interface DecisionActorPrincipal extends Principal {
    UUID actorId();

    BudgetRole role();

    Set<UUID> assignedProjectIds();

    @Override
    default String getName() {
        return actorId().toString();
    }
}
