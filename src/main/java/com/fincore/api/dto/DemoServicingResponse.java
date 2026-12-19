package com.fincore.api.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record DemoServicingResponse(
        UUID offerId,
        String status,
        BigDecimal principalAmount,
        BigDecimal totalContractualRepayment,
        BigDecimal recordedPayments,
        BigDecimal remainingDemoRepayment,
        OffsetDateTime demoDisbursementRecordedAt,
        List<Installment> installments) {

    public record Installment(
            int installmentNumber,
            BigDecimal amount,
            BigDecimal principal,
            BigDecimal interest,
            OffsetDateTime demoPaymentRecordedAt) {
    }
}
