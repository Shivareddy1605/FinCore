
package com.fincore.api.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record LoanOfferScheduleResponse(

        UUID offerId,

        Integer tenureMonths,

        BigDecimal principalAmount,

        BigDecimal totalInterest,

        BigDecimal totalRepayment,

        List<RepaymentInstallment> installments

) {

    public LoanOfferScheduleResponse {

        installments = List.copyOf(installments);
    }
}
