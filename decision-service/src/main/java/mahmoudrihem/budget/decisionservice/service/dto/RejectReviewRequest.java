package mahmoudrihem.budget.decisionservice.service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectReviewRequest(
        @NotBlank @Size(max = 2000) String reason
) {
}
