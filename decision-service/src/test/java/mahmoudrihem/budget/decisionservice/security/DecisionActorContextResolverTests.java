package mahmoudrihem.budget.decisionservice.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Set;
import java.util.UUID;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.junit.jupiter.api.Test;

class DecisionActorContextResolverTests {
    private final DecisionActorContextResolver resolver = new DecisionActorContextResolver();

    @Test
    void generatesCorrelationIdWhenOptionalHeaderIsAbsentAndPreservesSuppliedId() {
        DecisionActorPrincipal actor = new TestPrincipal(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of());

        var generated = resolver.resolve(actor, null);
        assertNotNull(generated.correlationId());

        UUID supplied = UUID.randomUUID();
        assertEquals(supplied, resolver.resolve(actor, supplied).correlationId());
    }

    private record TestPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }
}
