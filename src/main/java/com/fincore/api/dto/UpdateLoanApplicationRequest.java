
package com.fincore.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdateLoanApplicationRequest(

        @DecimalMin("0.01")
        @DecimalMax("9999999999999.99")
        @Digits(integer = 13, fraction = 2)
        BigDecimal requestedAmount,

        @Min(1)
        @Max(120)
        Integer requestedTenureMonths,

        @Size(max = 255)
        @Pattern(regexp = "(?s).*\\S.*",
                 message = "Purpose must not be blank")
        String purpose

) {
}
