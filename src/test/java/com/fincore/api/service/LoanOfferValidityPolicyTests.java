
package com.fincore.api.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.OffsetDateTime;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class LoanOfferValidityPolicyTests {

    private static final OffsetDateTime ISSUED_AT =
            OffsetDateTime.parse(
                    "2026-12-05T10:00:00Z"
            );

    private final LoanOfferValidityPolicy policy =
            new LoanOfferValidityPolicy(7);

    // ==========================================
    // VALIDITY CONFIGURATION
    // ==========================================

    @Test
    void sevenDayValidityIsCalculatedCorrectly() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertEquals(
                ISSUED_AT.plusDays(7),
                expiresAt
        );

        assertEquals(
                Duration.ofDays(7),
                Duration.between(
                        ISSUED_AT,
                        expiresAt
                )
        );

        assertEquals(7, policy.getValidityDays());
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1, 7, 15, 30, 90
    })
    void validConfigurationIsAccepted(int days) {

        LoanOfferValidityPolicy configuredPolicy =
                new LoanOfferValidityPolicy(days);

        assertEquals(
                days,
                configuredPolicy.getValidityDays()
        );

        assertEquals(
                ISSUED_AT.plusDays(days),
                configuredPolicy.calculateExpiration(
                        ISSUED_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            -10, -1, 0, 91, 365, Integer.MAX_VALUE
    })
    void invalidConfigurationIsRejected(int days) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new LoanOfferValidityPolicy(days)
                );

        assertEquals(
                "Loan offer validity must be between 1 and 90 days",
                exception.getMessage()
        );
    }

    // ==========================================
    // EXPIRATION BOUNDARY VERIFICATION
    // ==========================================

    @Test
    void offerIsValidImmediatelyAfterIssuance() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertFalse(
                policy.isExpired(
                        expiresAt,
                        ISSUED_AT
                )
        );
    }

    @Test
    void offerIsValidOneNanosecondBeforeDeadline() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertFalse(
                policy.isExpired(
                        expiresAt,
                        expiresAt.minusNanos(1)
                )
        );
    }

    @Test
    void offerExpiresExactlyAtDeadline() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertTrue(
                policy.isExpired(
                        expiresAt,
                        expiresAt
                )
        );
    }

    @Test
    void offerIsExpiredOneNanosecondAfterDeadline() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertTrue(
                policy.isExpired(
                        expiresAt,
                        expiresAt.plusNanos(1)
                )
        );
    }

    @Test
    void offerRemainsExpiredAfterDeadline() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        assertTrue(
                policy.isExpired(
                        expiresAt,
                        expiresAt.plusDays(30)
                )
        );
    }

    // ==========================================
    // HISTORICAL OFFER COMPATIBILITY
    // ==========================================

    @Test
    void historicalOfferWithoutDeadlineDoesNotExpire() {

        assertFalse(
                policy.isExpired(
                        null,
                        ISSUED_AT.plusYears(10)
                )
        );
    }

    // ==========================================
    // NULL TIMESTAMP VALIDATION
    // ==========================================

    @Test
    void nullIssuanceTimestampIsRejected() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> policy.calculateExpiration(null)
                );

        assertEquals(
                "Issuance timestamp is required",
                exception.getMessage()
        );
    }

    @Test
    void nullCurrentTimestampIsRejected() {

        OffsetDateTime expiresAt =
                policy.calculateExpiration(ISSUED_AT);

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> policy.isExpired(
                                expiresAt,
                                null
                        )
                );

        assertEquals(
                "Current timestamp is required",
                exception.getMessage()
        );
    }

    // ==========================================
    // TIMEZONE CONSISTENCY
    // ==========================================

    @Test
    void equivalentInstantsHaveSameExpirationResult() {

        OffsetDateTime deadlineUtc =
                OffsetDateTime.parse(
                        "2026-12-12T10:00:00Z"
                );

        OffsetDateTime deadlineIst =
                OffsetDateTime.parse(
                        "2026-12-12T15:30:00+05:30"
                );

        assertEquals(
                deadlineUtc.toInstant(),
                deadlineIst.toInstant()
        );

        assertTrue(
                policy.isExpired(
                        deadlineUtc,
                        deadlineIst
                )
        );

        assertFalse(
                policy.isExpired(
                        deadlineUtc,
                        deadlineIst.minusNanos(1)
                )
        );
    }

    @Test
    void expirationCalculationPreservesIssuanceOffset() {

        OffsetDateTime issuedAt =
                OffsetDateTime.parse(
                        "2026-12-05T15:30:00+05:30"
                );

        OffsetDateTime expiresAt =
                policy.calculateExpiration(issuedAt);

        assertEquals(
                issuedAt.getOffset(),
                expiresAt.getOffset()
        );

        assertEquals(
                Duration.ofDays(7),
                Duration.between(issuedAt, expiresAt)
        );
    }

    // ==========================================
    // EXISTING DEADLINE INDEPENDENCE
    // ==========================================

    @Test
    void configurationChangeDoesNotAlterExistingDeadline() {

        LoanOfferValidityPolicy originalPolicy =
                new LoanOfferValidityPolicy(7);

        LoanOfferValidityPolicy updatedPolicy =
                new LoanOfferValidityPolicy(30);

        OffsetDateTime existingDeadline =
                originalPolicy.calculateExpiration(
                        ISSUED_AT
                );

        OffsetDateTime currentTime =
                ISSUED_AT.plusDays(8);

        assertTrue(
                originalPolicy.isExpired(
                        existingDeadline,
                        currentTime
                )
        );

        assertTrue(
                updatedPolicy.isExpired(
                        existingDeadline,
                        currentTime
                )
        );

        assertEquals(
                ISSUED_AT.plusDays(7),
                existingDeadline
        );

        assertEquals(
                ISSUED_AT.plusDays(30),
                updatedPolicy.calculateExpiration(
                        ISSUED_AT
                )
        );
    }
}
