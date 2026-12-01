
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.dto.RepaymentInstallment;

import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Service
public class LoanCalculationService {

    private static final MathContext MC =
            new MathContext(34, RoundingMode.HALF_EVEN);

    private static final BigDecimal MONTHLY_RATE_DIVISOR =
            new BigDecimal("1200");

    public LoanCalculationResult calculate(
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths) {

        validateInputs(
                principal,
                annualRate,
                tenureMonths);

        principal = principal.setScale(2);
        annualRate = annualRate.setScale(4);

        BigDecimal months =
                BigDecimal.valueOf(tenureMonths);

        BigDecimal monthlyRate = annualRate.divide(
                MONTHLY_RATE_DIVISOR,
                MC);

        BigDecimal monthlyEmi;

        if (annualRate.signum() == 0) {

            monthlyEmi = principal.divide(
                    months,
                    2,
                    RoundingMode.HALF_UP);

        } else {

            BigDecimal factor = BigDecimal.ONE
                    .add(monthlyRate, MC)
                    .pow(tenureMonths, MC);

            BigDecimal numerator = principal
                    .multiply(monthlyRate, MC)
                    .multiply(factor, MC);

            BigDecimal denominator = factor
                    .subtract(BigDecimal.ONE, MC);

            monthlyEmi = numerator.divide(
                    denominator,
                    2,
                    RoundingMode.HALF_UP);
        }

        BigDecimal balance = principal;

        BigDecimal totalInterest =
                new BigDecimal("0.00");

        List<RepaymentInstallment> schedule =
                new ArrayList<>(tenureMonths);

        for (int month = 1;
             month <= tenureMonths;
             month++) {

            BigDecimal openingBalance = balance;

            BigDecimal interest = openingBalance
                    .multiply(monthlyRate, MC)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal principalPaid;

            if (month == tenureMonths) {

                // Clear remaining principal in final EMI.
                principalPaid = openingBalance;

            } else {

                principalPaid = monthlyEmi
                        .subtract(interest);

                if (principalPaid.signum() <= 0
                        || principalPaid.compareTo(balance) >= 0) {

                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Loan terms cannot produce a valid monthly schedule");
                }
            }

            BigDecimal installmentAmount =
                    principalPaid.add(interest);

            balance = openingBalance.subtract(
                    principalPaid);

            totalInterest = totalInterest.add(interest);

            schedule.add(
                    new RepaymentInstallment(
                            month,
                            openingBalance,
                            installmentAmount,
                            principalPaid,
                            interest,
                            balance
                    )
            );
        }

        BigDecimal totalRepayment =
                principal.add(totalInterest);

        if (totalRepayment.precision()
                - totalRepayment.scale() > 13) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Total repayment exceeds permitted amount");
        }

        return new LoanCalculationResult(
                principal,
                annualRate,
                tenureMonths,
                monthlyEmi,
                totalInterest,
                totalRepayment,
                schedule
        );
    }

    private void validateInputs(
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths) {

        if (principal == null || annualRate == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Principal and annual interest rate are required");
        }

        if (principal.signum() <= 0
                || principal.scale() > 2
                || principal.precision()
                    - principal.scale() > 13) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid principal amount");
        }

        if (annualRate.signum() < 0
                || annualRate.scale() > 4
                || annualRate.precision()
                    - annualRate.scale() > 3) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid annual interest rate");
        }

        if (tenureMonths < 1 || tenureMonths > 120) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tenure must be between 1 and 120 months");
        }
    }
}
