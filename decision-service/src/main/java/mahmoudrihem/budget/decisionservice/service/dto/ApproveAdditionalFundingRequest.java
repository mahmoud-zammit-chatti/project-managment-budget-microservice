package mahmoudrihem.budget.decisionservice.service.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record ApproveAdditionalFundingRequest(@NotNull @Future Instant deadline) {
}
