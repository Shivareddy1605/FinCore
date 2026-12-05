
package com.fincore.api.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record LoanOfferResponse(

        UUID id,

        UUID applicationId,

        Integer version,

        BigDecimal principalAmount,

        BigDecimal annualInterestRate,

        Integer tenureMonths,

        BigDecimal totalInterest,

        BigDecimal totalRepayment,

        String status,

        OffsetDateTime createdAt

) {
}
