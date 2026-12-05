
package com.fincore.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record CreateLoanOfferRequest(

        @NotNull(message = "Principal amount is required")
        @DecimalMin(
                value = "0.01",
                message = "Principal amount must be positive"
        )
        @Digits(
                integer = 13,
                fraction = 2,
                message = "Principal amount exceeds supported precision"
        )
        BigDecimal principalAmount,

        @NotNull(message = "Annual interest rate is required")
        @DecimalMin(
                value = "0.0",
                message = "Annual interest rate cannot be negative"
        )
        @Digits(
                integer = 3,
                fraction = 4,
                message = "Annual interest rate exceeds supported precision"
        )
        BigDecimal annualInterestRate,

        @NotNull(message = "Tenure is required")
        @Min(
                value = 1,
                message = "Tenure must be at least one month"
        )
        @Max(
                value = 120,
                message = "Tenure cannot exceed 120 months"
        )
        Integer tenureMonths

) {
}
