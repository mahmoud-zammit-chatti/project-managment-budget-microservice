package mahmoudrihem.budget.decisionservice.service.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record ApproveReviewRequest(
        @NotNull UUID categoryId,
        @NotNull @Future Instant deadline
) {
}
