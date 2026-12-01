
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import com.fincore.api.dto.RepaymentInstallment;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class LoanCalculationServiceTests {

    private final LoanCalculationService service =
            new LoanCalculationService();

    @Test
    void calculatesReducingBalanceEmi() {

        LoanCalculationResult result = service.calculate(
                new BigDecimal("100000.00"),
                new BigDecimal("12.0000"),
                12
        );

        assertEquals(
                new BigDecimal("8884.88"),
                result.monthlyEmi()
        );

        assertEquals(
                new BigDecimal("100000.00"),
                result.principalAmount()
        );

        assertEquals(12, result.tenureMonths());

        assertEquals(
                result.principalAmount()
                        .add(result.totalInterest()),
                result.totalRepayment()
        );

        assertTrue(
                result.totalInterest().signum() > 0
        );
    }

    @Test
    void calculatesZeroInterestLoan() {

        LoanCalculationResult result = service.calculate(
                new BigDecimal("120000.00"),
                BigDecimal.ZERO,
                12
        );

        assertEquals(
                new BigDecimal("10000.00"),
                result.monthlyEmi()
        );

        assertEquals(
                new BigDecimal("0.00"),
                result.totalInterest()
        );

        assertEquals(
                new BigDecimal("120000.00"),
                result.totalRepayment()
        );
    }

    @Test
    void calculatesSingleMonthLoan() {

        LoanCalculationResult result = service.calculate(
                new BigDecimal("10000.00"),
                new BigDecimal("12.0000"),
                1
        );

        assertEquals(
                new BigDecimal("10100.00"),
                result.monthlyEmi()
        );

        assertEquals(
                new BigDecimal("100.00"),
                result.totalInterest()
        );

        assertEquals(
                new BigDecimal("10100.00"),
                result.totalRepayment()
        );
    }

    @Test
    void rejectsZeroPrincipal() {

        assertThrows(
                ResponseStatusException.class,
                () -> service.calculate(
                        BigDecimal.ZERO,
                        new BigDecimal("12.00"),
                        12
                )
        );
    }

    @Test
    void rejectsNegativeInterestRate() {

        assertThrows(
                ResponseStatusException.class,
                () -> service.calculate(
                        new BigDecimal("100000.00"),
                        new BigDecimal("-12.00"),
                        12
                )
        );
    }

    @Test
    void rejectsInvalidTenure() {

        assertThrows(
                ResponseStatusException.class,
                () -> service.calculate(
                        new BigDecimal("100000.00"),
                        new BigDecimal("12.00"),
                        0
                )
        );

        assertThrows(
                ResponseStatusException.class,
                () -> service.calculate(
                        new BigDecimal("100000.00"),
                        new BigDecimal("12.00"),
                        121
                )
        );
    }

    @Test
    void rejectsExcessMonetaryPrecision() {

        assertThrows(
                ResponseStatusException.class,
                () -> service.calculate(
                        new BigDecimal("100000.001"),
                        new BigDecimal("12.00"),
                        12
                )
        );
    }

@Test
void generatesCorrectNumberOfInstallments() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    assertEquals(
            12,
            result.repaymentSchedule().size()
    );

    for (int i = 0; i < 12; i++) {

        assertEquals(
                i + 1,
                result.repaymentSchedule()
                        .get(i)
                        .installmentNumber()
        );
    }
}

@Test
void calculatesCorrectFirstInstallment() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    RepaymentInstallment first =
            result.repaymentSchedule().get(0);

    assertEquals(
            new BigDecimal("100000.00"),
            first.openingBalance()
    );

    assertEquals(
            new BigDecimal("8884.88"),
            first.installmentAmount()
    );

    assertEquals(
            new BigDecimal("1000.00"),
            first.interestAmount()
    );

    assertEquals(
            new BigDecimal("7884.88"),
            first.principalAmount()
    );

    assertEquals(
            new BigDecimal("92115.12"),
            first.closingBalance()
    );
}

@Test
void reconcilesEntireRepaymentSchedule() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    BigDecimal totalPrincipal =
            new BigDecimal("0.00");

    BigDecimal totalInterest =
            new BigDecimal("0.00");

    BigDecimal totalPayments =
            new BigDecimal("0.00");

    BigDecimal previousBalance =
            result.principalAmount();

    for (RepaymentInstallment installment
            : result.repaymentSchedule()) {

        assertEquals(
                previousBalance,
                installment.openingBalance()
        );

        assertEquals(
                installment.principalAmount()
                        .add(installment.interestAmount()),
                installment.installmentAmount()
        );

        assertEquals(
                installment.openingBalance()
                        .subtract(installment.principalAmount()),
                installment.closingBalance()
        );

        assertTrue(
                installment.closingBalance().signum() >= 0
        );

        totalPrincipal = totalPrincipal.add(
                installment.principalAmount());

        totalInterest = totalInterest.add(
                installment.interestAmount());

        totalPayments = totalPayments.add(
                installment.installmentAmount());

        previousBalance =
                installment.closingBalance();
    }

    assertEquals(
            result.principalAmount(),
            totalPrincipal
    );

    assertEquals(
            result.totalInterest(),
            totalInterest
    );

    assertEquals(
            result.totalRepayment(),
            totalPayments
    );

    assertEquals(
            new BigDecimal("0.00"),
            previousBalance
    );
}

@Test
void adjustsFinalInstallmentForRounding() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("100000.00"),
            BigDecimal.ZERO,
            3
    );

    assertEquals(
            new BigDecimal("33333.33"),
            result.monthlyEmi()
    );

    RepaymentInstallment last =
            result.repaymentSchedule().get(2);

    assertEquals(
            new BigDecimal("33333.34"),
            last.installmentAmount()
    );

    assertEquals(
            new BigDecimal("0.00"),
            last.closingBalance()
    );

    assertEquals(
            new BigDecimal("100000.00"),
            result.totalRepayment()
    );
}

@Test
void calculatesExactInterestForTwoMonthLoan() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("10000.00"),
            new BigDecimal("12.0000"),
            2
    );

    assertEquals(
            new BigDecimal("5075.12"),
            result.monthlyEmi()
    );

    assertEquals(
            new BigDecimal("150.25"),
            result.totalInterest()
    );

    assertEquals(
            new BigDecimal("10150.25"),
            result.totalRepayment()
    );
}

@Test
void supportsMaximumTenure() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("1000000.00"),
            new BigDecimal("12.0000"),
            120
    );

    assertEquals(
            120,
            result.repaymentSchedule().size()
    );

    assertEquals(
            new BigDecimal("0.00"),
            result.repaymentSchedule()
                    .get(119)
                    .closingBalance()
    );
}

@Test
void rejectsNegativePrincipal() {

    assertThrows(
            ResponseStatusException.class,
            () -> service.calculate(
                    new BigDecimal("-100000.00"),
                    new BigDecimal("12.0000"),
                    12
            )
    );
}

@Test
void rejectsExcessInterestRatePrecision() {

    assertThrows(
            ResponseStatusException.class,
            () -> service.calculate(
                    new BigDecimal("100000.00"),
                    new BigDecimal("12.12345"),
                    12
            )
    );
}

@Test
void repaymentScheduleCannotBeModified() {

    LoanCalculationResult result = service.calculate(
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    assertThrows(
            UnsupportedOperationException.class,
            () -> result.repaymentSchedule().clear()
    );

    assertEquals(
            12,
            result.repaymentSchedule().size()
    );
}

}
