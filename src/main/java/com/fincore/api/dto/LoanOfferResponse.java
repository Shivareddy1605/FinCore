
package com.fincore.api.dto;

import com.fincore.api.entity.LoanOffer;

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

        OffsetDateTime createdAt,

        OffsetDateTime issuedAt,

        OffsetDateTime expiresAt

) {

    public static LoanOfferResponse from(LoanOffer offer) {

        return new LoanOfferResponse(
                offer.getId(),
                offer.getApplicationId(),
                offer.getVersion(),
                offer.getPrincipalAmount(),
                offer.getAnnualInterestRate(),
                offer.getTenureMonths(),
                offer.getTotalInterest(),
                offer.getTotalRepayment(),
                offer.getStatus(),
                offer.getCreatedAt(),
                offer.getIssuedAt(),
                offer.getExpiresAt()
        );
    }
}
