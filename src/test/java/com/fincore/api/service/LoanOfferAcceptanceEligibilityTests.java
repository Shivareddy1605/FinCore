
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferAcceptanceEligibilityTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrowerId = createBorrower();
    }

    // ==========================================
    // ACCEPTANCE ELIGIBILITY VERIFICATION
    // ==========================================

    @Test
    void borrowerCannotAcceptOfferForRejectedApplication() {

        // 1. Create a rejected application.

        UUID applicationId = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Acceptance eligibility verification"
        );

        application.setStatus("REJECTED");

        applicationRepository.saveAndFlush(application);

        // 2. Create a synthetic historical draft.
        //
        // Deliberately bypass the normal draft creation
        // and issuance service eligibility checks.

        UUID offerId = UUID.randomUUID();

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                "DRAFT"
        );

        offerRepository.saveAndFlush(offer);

        ValiditySnapshot draftValidity =
                readValidity(offerId);

        assertNotNull(draftValidity);

        assertNull(draftValidity.issuedAt());

        assertNull(draftValidity.expiresAt());

        // 3. Populate a financially valid schedule.

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        // 4. Create a synthetic issued offer directly.
        //
        // Supply valid timestamps so acceptance must
        // fail because of application eligibility,
        // not because of missing or expired validity.

        int updatedRows = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = statement_timestamp(),
                    expires_at = statement_timestamp()
                        + INTERVAL '168 hours'
                WHERE id = ?
                """,
                offerId
        );

        assertEquals(1, updatedRows);

        assertEquals(
                "ISSUED",
                getOfferStatus(offerId)
        );

        assertEquals(
                "REJECTED",
                getApplicationStatus(applicationId)
        );

        assertFinancialIntegrity(offerId);

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        assertValidIssuanceTimestamps(originalValidity);

        // Verify that the offer is not expired.

        OffsetDateTime currentTime =
                jdbcTemplate.queryForObject(
                        "SELECT clock_timestamp()",
                        (rs, rowNum) -> rs.getObject(
                                1,
                                OffsetDateTime.class
                        )
                );

        assertNotNull(currentTime);

        assertTrue(
                currentTime.isBefore(
                        originalValidity.expiresAt()
                ),
                "Synthetic offer must not be expired"
        );

        // 5. Attempt acceptance as the rightful owner.

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.acceptOffer(
                                borrowerId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Only offers for approved applications can be accepted",
                exception.getReason()
        );

        // 6. Verify that the rejected acceptance
        // did not modify any contractual records.

        assertEquals(
                "ISSUED",
                getOfferStatus(offerId)
        );

        assertEquals(
                "REJECTED",
                getApplicationStatus(applicationId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );

        assertFinancialIntegrity(offerId);

        assertEquals(
                originalValidity,
                readValidity(offerId),
                "Rejected acceptance must preserve validity timestamps"
        );

        // 7. Report the verified outcome.

        System.out.println();

        System.out.println(
                "=== ACCEPTANCE ELIGIBILITY VERIFIED ==="
        );

        System.out.println(
                "Borrower ownership: VALID"
        );

        System.out.println(
                "Application status: REJECTED"
        );

        System.out.println(
                "Original offer status: ISSUED"
        );

        System.out.println(
                "Validity timestamps: PRESENT"
        );

        System.out.println(
                "Expiration deadline: NOT EXPIRED"
        );

        System.out.println(
                "Acceptance rejected: HTTP 409"
        );

        System.out.println(
                "Final offer status: "
                        + getOfferStatus(offerId)
        );

        System.out.println(
                "ACCEPTED audit events: "
                        + acceptanceAuditCount(offerId)
        );

        System.out.println(
                "Repayment installments preserved: 12"
        );

        System.out.println(
                "Validity timestamps: UNCHANGED"
        );

        System.out.println(
                "Financial integrity: VERIFIED"
        );

        System.out.println(
                "======================================="
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createBorrower() {

        UUID id = UUID.randomUUID();

        UserAccount borrower = new UserAccount(id);

        borrower.setEmail(
                "acceptance-eligibility-"
                        + id
                        + "@example.com"
        );

        borrower.setPasswordHash(
                "test-password-hash"
        );

        borrower.setRole("BORROWER");

        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        return id;
    }

    // ==========================================
    // VALIDITY TIMESTAMP VERIFICATION
    // ==========================================

    private record ValiditySnapshot(
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private ValiditySnapshot readValidity(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT created_at, issued_at, expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new ValiditySnapshot(
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class
                        ),
                        rs.getObject(
                                "issued_at",
                                OffsetDateTime.class
                        ),
                        rs.getObject(
                                "expires_at",
                                OffsetDateTime.class
                        )
                ),
                offerId
        );
    }

    private void assertValidIssuanceTimestamps(
            ValiditySnapshot snapshot) {

        assertNotNull(snapshot);

        assertNotNull(snapshot.createdAt());

        assertNotNull(snapshot.issuedAt());

        assertNotNull(snapshot.expiresAt());

        assertFalse(
                snapshot.issuedAt()
                        .isBefore(snapshot.createdAt())
        );

        assertTrue(
                snapshot.expiresAt()
                        .isAfter(snapshot.issuedAt())
        );

        assertEquals(
                Duration.ofDays(7),
                Duration.between(
                        snapshot.issuedAt(),
                        snapshot.expiresAt()
                )
        );
    }

    // ==========================================
    // DATABASE VERIFICATION
    // ==========================================

    private String getOfferStatus(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_offers
                WHERE id = ?
                """,
                String.class,
                offerId
        );
    }

    private String getApplicationStatus(
            UUID applicationId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_applications
                WHERE id = ?
                """,
                String.class,
                applicationId
        );
    }

    private long acceptanceAuditCount(UUID offerId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'ACCEPTED'
                """,
                Long.class,
                offerId
        );

        assertNotNull(count);

        return count;
    }

    // ==========================================
    // FINANCIAL INTEGRITY VERIFICATION
    // ==========================================

    private void assertFinancialIntegrity(UUID offerId) {

        jdbcTemplate.queryForObject(
                """
                SELECT
                    principal_amount,
                    annual_interest_rate,
                    tenure_months,
                    total_interest,
                    total_repayment
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> {

                    assertMoneyEquals(
                            PRINCIPAL,
                            rs.getBigDecimal(
                                    "principal_amount")
                    );

                    assertMoneyEquals(
                            ANNUAL_RATE,
                            rs.getBigDecimal(
                                    "annual_interest_rate")
                    );

                    assertEquals(
                            TENURE,
                            rs.getInt("tenure_months")
                    );

                    assertMoneyEquals(
                            TOTAL_INTEREST,
                            rs.getBigDecimal(
                                    "total_interest")
                    );

                    assertMoneyEquals(
                            TOTAL_REPAYMENT,
                            rs.getBigDecimal(
                                    "total_repayment")
                    );

                    return Boolean.TRUE;
                },
                offerId
        );

        jdbcTemplate.queryForObject(
                """
                SELECT
                    COUNT(*) AS installments,
                    SUM(principal_amount) AS principal,
                    SUM(interest_amount) AS interest,
                    SUM(installment_amount) AS repayment
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                (rs, rowNum) -> {

                    assertEquals(
                            (long) TENURE,
                            rs.getLong("installments")
                    );

                    assertMoneyEquals(
                            PRINCIPAL,
                            rs.getBigDecimal("principal")
                    );

                    assertMoneyEquals(
                            TOTAL_INTEREST,
                            rs.getBigDecimal("interest")
                    );

                    assertMoneyEquals(
                            TOTAL_REPAYMENT,
                            rs.getBigDecimal("repayment")
                    );

                    return Boolean.TRUE;
                },
                offerId
        );

        BigDecimal finalBalance =
                jdbcTemplate.queryForObject(
                        """
                        SELECT closing_balance
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                          AND installment_number = ?
                        """,
                        BigDecimal.class,
                        offerId,
                        TENURE
                );

        assertMoneyEquals(
                BigDecimal.ZERO,
                finalBalance
        );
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
