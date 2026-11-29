
package com.fincore.api.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record LoanApplicationResponse(

        UUID id,

        BigDecimal requestedAmount,

        Integer requestedTenureMonths,

        String purpose,

        String status,

        OffsetDateTime createdAt,

        OffsetDateTime updatedAt

) {
}
