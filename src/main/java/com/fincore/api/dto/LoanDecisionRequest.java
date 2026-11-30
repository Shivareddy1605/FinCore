
package com.fincore.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LoanDecisionRequest(

        @NotNull(message = "Decision is required")
        String decision,

        @NotBlank(message = "Reason is required")
        @Size(
                max = 1000,
                message = "Reason cannot exceed 1000 characters"
        )
        String reason

) {
}
