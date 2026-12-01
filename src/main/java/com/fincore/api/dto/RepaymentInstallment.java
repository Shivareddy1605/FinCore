
package com.fincore.api.dto;

import java.math.BigDecimal;

public record RepaymentInstallment(

        int installmentNumber,

        BigDecimal openingBalance,

        BigDecimal installmentAmount,

        BigDecimal principalAmount,

        BigDecimal interestAmount,

        BigDecimal closingBalance

) {
}
