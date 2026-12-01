
package com.fincore.api.dto;

import java.math.BigDecimal;
import java.util.List;

public record LoanCalculationResult(

        BigDecimal principalAmount,

        BigDecimal annualInterestRate,

        int tenureMonths,

        BigDecimal monthlyEmi,

        BigDecimal totalInterest,

        BigDecimal totalRepayment,

        List<RepaymentInstallment> repaymentSchedule

) {
    public LoanCalculationResult {
        repaymentSchedule = List.copyOf(repaymentSchedule);
    }
}
