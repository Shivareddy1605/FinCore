
package com.fincore.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Objects;

@Component
public class LoanOfferValidityPolicy {

    private final int validityDays;

    public LoanOfferValidityPolicy(
            @Value("${fincore.loan-offer.validity-days:7}")
            int validityDays) {

        if (validityDays < 1 || validityDays > 90) {

            throw new IllegalArgumentException(
                    "Loan offer validity must be between 1 and 90 days"
            );
        }

        this.validityDays = validityDays;
    }

    public OffsetDateTime calculateExpiration(
            OffsetDateTime issuedAt) {

        Objects.requireNonNull(
                issuedAt,
                "Issuance timestamp is required"
        );

        return issuedAt.plusDays(validityDays);
    }

    public boolean isExpired(
            OffsetDateTime expiresAt,
            OffsetDateTime currentTime) {

        Objects.requireNonNull(
                currentTime,
                "Current timestamp is required"
        );

        // Historical offers may not have a deadline.

        if (expiresAt == null) {
            return false;
        }

        // The offer expires exactly at its deadline.

        return !currentTime.isBefore(expiresAt);
    }

    public int getValidityDays() {

        return validityDays;
    }
}
