
package com.fincore.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateLoanApplicationRequest(

        @NotNull
        @DecimalMin("0.01")
        @DecimalMax("9999999999999.99")
        @Digits(integer = 13, fraction = 2)
        BigDecimal requestedAmount,

        @NotNull
        @Min(1)
        @Max(120)
        Integer requestedTenureMonths,

        @NotBlank
        @Size(max = 255)
        String purpose

) {
}
