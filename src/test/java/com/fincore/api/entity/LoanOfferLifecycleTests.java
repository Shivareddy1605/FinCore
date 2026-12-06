
package com.fincore.api.entity;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LoanOfferLifecycleTests {

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    private static final OffsetDateTime ISSUED_AT =
            OffsetDateTime.parse("2026-12-06T10:00:00Z");

    private static final OffsetDateTime EXPIRES_AT =
            ISSUED_AT.plusDays(7);

    // ==========================================
    // VALID LIFECYCLE TRANSITIONS
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "DRAFT, issue, ISSUED",
            "ISSUED, accept, ACCEPTED",
            "ISSUED, expire, EXPIRED",
            "DRAFT, withdraw, WITHDRAWN",
            "ISSUED, withdraw, WITHDRAWN"
    })
    void shouldAllowValidLifecycleTransitions(
            String initialStatus,
            String operation,
            String expectedStatus) {

        LoanOffer offer = createOffer(initialStatus);

        executeOperation(offer, operation);

        assertEquals(
                expectedStatus,
                offer.getStatus()
        );

        if ("issue".equals(operation)) {

            assertEquals(
                    ISSUED_AT,
                    offer.getIssuedAt()
            );

            assertEquals(
                    EXPIRES_AT,
                    offer.getExpiresAt()
            );
        }

        assertFinancialTermsUnchanged(offer);
    }

    // ==========================================
    // INVALID LIFECYCLE TRANSITIONS
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "ISSUED, issue",
            "ACCEPTED, issue",
            "EXPIRED, issue",
            "WITHDRAWN, issue",

            "DRAFT, accept",
            "ACCEPTED, accept",
            "EXPIRED, accept",
            "WITHDRAWN, accept",

            "DRAFT, expire",
            "ACCEPTED, expire",
            "EXPIRED, expire",
            "WITHDRAWN, expire",

            "ACCEPTED, withdraw",
            "EXPIRED, withdraw",
            "WITHDRAWN, withdraw"
    })
    void shouldRejectInvalidLifecycleTransitions(
            String initialStatus,
            String operation) {

        LoanOffer offer = createOffer(initialStatus);

        OffsetDateTime originalIssuedAt =
                offer.getIssuedAt();

        OffsetDateTime originalExpiresAt =
                offer.getExpiresAt();

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> executeOperation(
                                offer,
                                operation
                        )
                );

        assertNotNull(exception.getMessage());

        assertTrue(
                exception.getMessage()
                        .contains(initialStatus)
        );

        assertEquals(
                initialStatus,
                offer.getStatus()
        );

        assertEquals(
                originalIssuedAt,
                offer.getIssuedAt()
        );

        assertEquals(
                originalExpiresAt,
                offer.getExpiresAt()
        );

        assertFinancialTermsUnchanged(offer);
    }

    // ==========================================
    // STATUS QUERY METHODS
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "DRAFT",
            "ISSUED",
            "ACCEPTED",
            "EXPIRED",
            "WITHDRAWN"
    })
    void shouldIdentifyCurrentStatusCorrectly(
            String status) {

        LoanOffer offer = createOffer(status);

        assertEquals(
                "DRAFT".equals(status),
                offer.isDraft()
        );

        assertEquals(
                "ISSUED".equals(status),
                offer.isIssued()
        );

        assertEquals(
                "ACCEPTED".equals(status),
                offer.isAccepted()
        );

        assertEquals(
                "EXPIRED".equals(status),
                offer.isExpired()
        );

        assertEquals(
                "WITHDRAWN".equals(status),
                offer.isWithdrawn()
        );
    }

    // ==========================================
    // TERMINAL STATUS VERIFICATION
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "DRAFT, false",
            "ISSUED, false",
            "ACCEPTED, true",
            "EXPIRED, true",
            "WITHDRAWN, true"
    })
    void shouldIdentifyTerminalStatuses(
            String status,
            boolean expectedTerminal) {

        LoanOffer offer = createOffer(status);

        assertEquals(
                expectedTerminal,
                offer.isTerminal()
        );
    }

    // ==========================================
    // COMPLETE LIFECYCLE VERIFICATION
    // ==========================================

    @Test
    void shouldCompleteDraftToAcceptedLifecycle() {

        LoanOffer offer = createOffer("DRAFT");

        UUID originalId = offer.getId();

        UUID originalApplicationId =
                offer.getApplicationId();

        Integer originalVersion =
                offer.getVersion();

        assertTrue(offer.isDraft());

        assertFalse(offer.isTerminal());

        assertNull(offer.getIssuedAt());

        assertNull(offer.getExpiresAt());

        offer.issue(
                ISSUED_AT,
                EXPIRES_AT
        );

        assertTrue(offer.isIssued());

        assertFalse(offer.isTerminal());

        assertEquals(
                ISSUED_AT,
                offer.getIssuedAt()
        );

        assertEquals(
                EXPIRES_AT,
                offer.getExpiresAt()
        );

        offer.accept();

        assertTrue(offer.isAccepted());

        assertTrue(offer.isTerminal());

        assertEquals(originalId, offer.getId());

        assertEquals(
                originalApplicationId,
                offer.getApplicationId()
        );

        assertEquals(
                originalVersion,
                offer.getVersion()
        );

        assertEquals(
                ISSUED_AT,
                offer.getIssuedAt()
        );

        assertEquals(
                EXPIRES_AT,
                offer.getExpiresAt()
        );

        assertFinancialTermsUnchanged(offer);
    }

    // ==========================================
    // VALIDITY TIMESTAMP VALIDATION
    // ==========================================

    @Test
    void shouldRejectNullIssuanceTimestamp() {

        LoanOffer offer = createOffer("DRAFT");

        assertThrows(
                IllegalArgumentException.class,
                () -> offer.issue(
                        null,
                        EXPIRES_AT
                )
        );

        assertUnissuedDraft(offer);
    }

    @Test
    void shouldRejectNullExpirationTimestamp() {

        LoanOffer offer = createOffer("DRAFT");

        assertThrows(
                IllegalArgumentException.class,
                () -> offer.issue(
                        ISSUED_AT,
                        null
                )
        );

        assertUnissuedDraft(offer);
    }

    @Test
    void shouldRejectExpirationEqualToIssuance() {

        LoanOffer offer = createOffer("DRAFT");

        assertThrows(
                IllegalArgumentException.class,
                () -> offer.issue(
                        ISSUED_AT,
                        ISSUED_AT
                )
        );

        assertUnissuedDraft(offer);
    }

    @Test
    void shouldRejectExpirationBeforeIssuance() {

        LoanOffer offer = createOffer("DRAFT");

        assertThrows(
                IllegalArgumentException.class,
                () -> offer.issue(
                        ISSUED_AT,
                        ISSUED_AT.minusSeconds(1)
                )
        );

        assertUnissuedDraft(offer);
    }

    @Test
    void duplicateIssuanceCannotChangeTimestamps() {

        LoanOffer offer = createOffer("DRAFT");

        offer.issue(
                ISSUED_AT,
                EXPIRES_AT
        );

        assertThrows(
                IllegalStateException.class,
                () -> offer.issue(
                        ISSUED_AT.plusDays(1),
                        EXPIRES_AT.plusDays(1)
                )
        );

        assertTrue(offer.isIssued());

        assertEquals(
                ISSUED_AT,
                offer.getIssuedAt()
        );

        assertEquals(
                EXPIRES_AT,
                offer.getExpiresAt()
        );

        assertFinancialTermsUnchanged(offer);
    }

    @Test
    void expirationPreservesValidityTimestamps() {

        LoanOffer offer = createOffer("DRAFT");

        offer.issue(
                ISSUED_AT,
                EXPIRES_AT
        );

        offer.expire();

        assertTrue(offer.isExpired());

        assertEquals(
                ISSUED_AT,
                offer.getIssuedAt()
        );

        assertEquals(
                EXPIRES_AT,
                offer.getExpiresAt()
        );

        assertFinancialTermsUnchanged(offer);
    }

    @Test
    void withdrawalPreservesIssuedValidityTimestamps() {

        LoanOffer offer = createOffer("DRAFT");

        offer.issue(
                ISSUED_AT,
                EXPIRES_AT
        );

        offer.withdraw();

        assertTrue(offer.isWithdrawn());

        assertEquals(
                ISSUED_AT,
                offer.getIssuedAt()
        );

        assertEquals(
                EXPIRES_AT,
                offer.getExpiresAt()
        );

        assertFinancialTermsUnchanged(offer);
    }

    @Test
    void withdrawingDraftDoesNotAssignTimestamps() {

        LoanOffer offer = createOffer("DRAFT");

        offer.withdraw();

        assertTrue(offer.isWithdrawn());

        assertNull(offer.getIssuedAt());

        assertNull(offer.getExpiresAt());

        assertFinancialTermsUnchanged(offer);
    }

    // ==========================================
    // HELPER METHODS
    // ==========================================

    private LoanOffer createOffer(String status) {

        return new LoanOffer(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                status
        );
    }

    private void executeOperation(
            LoanOffer offer,
            String operation) {

        switch (operation) {

            case "issue" -> offer.issue(
                    ISSUED_AT,
                    EXPIRES_AT
            );

            case "accept" -> offer.accept();

            case "expire" -> offer.expire();

            case "withdraw" -> offer.withdraw();

            default -> throw new IllegalArgumentException(
                    "Unsupported operation: " + operation
            );
        }
    }

    private void assertUnissuedDraft(LoanOffer offer) {

        assertTrue(offer.isDraft());

        assertNull(offer.getIssuedAt());

        assertNull(offer.getExpiresAt());

        assertFinancialTermsUnchanged(offer);
    }

    private void assertFinancialTermsUnchanged(
            LoanOffer offer) {

        assertMoneyEquals(
                PRINCIPAL,
                offer.getPrincipalAmount()
        );

        assertMoneyEquals(
                ANNUAL_RATE,
                offer.getAnnualInterestRate()
        );

        assertMoneyEquals(
                TOTAL_INTEREST,
                offer.getTotalInterest()
        );

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                offer.getTotalRepayment()
        );

        assertEquals(
                TENURE,
                offer.getTenureMonths()
        );

        assertEquals(1, offer.getVersion());
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual
        );
    }
}
