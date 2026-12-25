package mahmoudrihem.budget.decisionservice.service.dto;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record BudgetAccessContext(
        UUID actorId,
        BudgetRole role,
        Set<UUID> assignedProjectIds,
        UUID correlationId
) {
    public BudgetAccessContext {
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(role);
        assignedProjectIds = Set.copyOf(assignedProjectIds);
    }
}