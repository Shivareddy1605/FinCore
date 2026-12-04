
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.dto.RepaymentInstallment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferHistoricalReconciliationTests {

    @Autowired
    private LoanCalculationService calculationService;

    private static final BigDecimal HISTORICAL_PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal HISTORICAL_RATE =
            new BigDecimal("12.0000");

    private static final int HISTORICAL_TENURE = 12;

    private static final BigDecimal HISTORICAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal HISTORICAL_REPAYMENT =
            new BigDecimal("106618.53");

    @Test
    void currentCalculationMatchesHistoricalOffer() {

        // Recalculate using the existing calculation engine.

        LoanCalculationResult calculation =
                calculationService.calculate(
                        HISTORICAL_PRINCIPAL,
                        HISTORICAL_RATE,
                        HISTORICAL_TENURE
                );

        // Calculate totals from individual installments.

        BigDecimal schedulePrincipal =
                calculation.repaymentSchedule()
                        .stream()
                        .map(RepaymentInstallment::principalAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal scheduleInterest =
                calculation.repaymentSchedule()
                        .stream()
                        .map(RepaymentInstallment::interestAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal scheduleRepayment =
                calculation.repaymentSchedule()
                        .stream()
                        .map(RepaymentInstallment::installmentAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Display reconciliation results.

        System.out.println();
        System.out.println("=== HISTORICAL OFFER RECONCILIATION ===");

        System.out.println(
                "Historical principal: " + HISTORICAL_PRINCIPAL);

        System.out.println(
                "Calculated principal: "
                        + calculation.principalAmount());

        System.out.println(
                "Historical interest: " + HISTORICAL_INTEREST);

        System.out.println(
                "Calculated interest: "
                        + calculation.totalInterest());

        System.out.println(
                "Historical repayment: " + HISTORICAL_REPAYMENT);

        System.out.println(
                "Calculated repayment: "
                        + calculation.totalRepayment());

        System.out.println(
                "Interest difference: "
                        + calculation.totalInterest()
                                .subtract(HISTORICAL_INTEREST));

        System.out.println(
                "Repayment difference: "
                        + calculation.totalRepayment()
                                .subtract(HISTORICAL_REPAYMENT));

        System.out.println(
                "Installment count: "
                        + calculation.repaymentSchedule().size());

        System.out.println(
                "=======================================");

        // Verify all contractual financial values.

        assertAll(
                "Historical financial reconciliation",

                () -> assertMoneyEquals(
                        HISTORICAL_PRINCIPAL,
                        calculation.principalAmount()),

                () -> assertMoneyEquals(
                        HISTORICAL_RATE,
                        calculation.annualInterestRate()),

                () -> assertEquals(
                        HISTORICAL_TENURE,
                        calculation.tenureMonths()),

                () -> assertMoneyEquals(
                        HISTORICAL_INTEREST,
                        calculation.totalInterest()),

                () -> assertMoneyEquals(
                        HISTORICAL_REPAYMENT,
                        calculation.totalRepayment()),

                () -> assertEquals(
                        HISTORICAL_TENURE,
                        calculation.repaymentSchedule().size()),

                () -> assertMoneyEquals(
                        HISTORICAL_PRINCIPAL,
                        schedulePrincipal),

                () -> assertMoneyEquals(
                        HISTORICAL_INTEREST,
                        scheduleInterest),

                () -> assertMoneyEquals(
                        HISTORICAL_REPAYMENT,
                        scheduleRepayment)
        );

        // Verify the final outstanding balance.

        RepaymentInstallment finalInstallment =
                calculation.repaymentSchedule()
                        .get(HISTORICAL_TENURE - 1);

        assertMoneyEquals(
                BigDecimal.ZERO,
                finalInstallment.closingBalance());
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(expected);
        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual
        );
    }
}
