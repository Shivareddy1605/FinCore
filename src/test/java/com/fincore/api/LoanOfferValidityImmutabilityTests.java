
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferScheduleBackfillService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferValidityImmutabilityTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    private UUID offerId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    private static final String IMMUTABILITY_ERROR =
            "Loan offer validity timestamps cannot be modified";

    private static final String REQUIRED_TIMESTAMPS_ERROR =
            "Loan offer issuance requires both validity timestamps";

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        UUID borrowerId = UUID.randomUUID();

        UUID applicationId = UUID.randomUUID();

        offerId = UUID.randomUUID();

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "validity-immutability-"
                        + borrowerId
                        + "@example.com"
        );

        borrower.setPasswordHash("test-password-hash");

        borrower.setRole("BORROWER");

        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Database validity immutability verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Establish historical creation time before
        // generating the immutable repayment schedule.
        //
        // Ordinary tests still issue offers using
        // the current database timestamp.

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO loan_offers (
                            id,
                            application_id,
                            version,
                            principal_amount,
                            annual_interest_rate,
                            tenure_months,
                            total_interest,
                            total_repayment,
                            status,
                            created_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            'DRAFT',
                            clock_timestamp()
                                - INTERVAL '240 hours'
                        )
                        """,
                        offerId,
                        applicationId,
                        1,
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE,
                        TOTAL_INTEREST,
                        TOTAL_REPAYMENT
                )
        );

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        assertUnissuedDraft();

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 1: VALID ISSUANCE
    // ==========================================

    @Test
    void shouldAllowIssuanceWithValidTimestamps() {

        issueOffer();

        ValiditySnapshot snapshot = readValidity();

        assertEquals("ISSUED", snapshot.status());

        assertNotNull(snapshot.issuedAt());

        assertNotNull(snapshot.expiresAt());

        assertFalse(
                snapshot.issuedAt()
                        .isBefore(snapshot.createdAt())
        );

        assertEquals(
                Duration.ofDays(7),
                Duration.between(
                        snapshot.issuedAt(),
                        snapshot.expiresAt()
                )
        );

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 2: BOTH TIMESTAMPS MISSING
    // ==========================================

    @Test
    void shouldRejectIssuanceWithoutTimestamps() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED'
                WHERE id = ?
                """,
                REQUIRED_TIMESTAMPS_ERROR
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 3: ISSUANCE TIMESTAMP MISSING
    // ==========================================

    @Test
    void shouldRejectIssuanceWithoutIssuedAt() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    expires_at = statement_timestamp()
                        + INTERVAL '168 hours'
                WHERE id = ?
                """,
                REQUIRED_TIMESTAMPS_ERROR
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 4: EXPIRATION TIMESTAMP MISSING
    // ==========================================

    @Test
    void shouldRejectIssuanceWithoutExpiresAt() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = statement_timestamp()
                WHERE id = ?
                """,
                REQUIRED_TIMESTAMPS_ERROR
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 5: ISSUANCE BEFORE CREATION
    // ==========================================

    @Test
    void shouldRejectIssuanceBeforeCreation() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = created_at
                        - INTERVAL '1 second',
                    expires_at = created_at
                        + INTERVAL '168 hours'
                WHERE id = ?
                """,
                "Loan offer issuance cannot precede creation"
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 6: EXPIRATION EQUAL TO ISSUANCE
    // ==========================================

    @Test
    void shouldRejectExpirationEqualToIssuance() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = statement_timestamp(),
                    expires_at = statement_timestamp()
                WHERE id = ?
                """,
                "Loan offer expiration must be after issuance"
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 7: EXPIRATION BEFORE ISSUANCE
    // ==========================================

    @Test
    void shouldRejectExpirationBeforeIssuance() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = statement_timestamp(),
                    expires_at = statement_timestamp()
                        - INTERVAL '1 second'
                WHERE id = ?
                """,
                "Loan offer expiration must be after issuance"
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 8: TIMESTAMPS ON DRAFT
    // ==========================================

    @Test
    void shouldRejectAssigningTimestampsToDraft() {

        assertRejected(
                """
                UPDATE loan_offers
                SET issued_at = statement_timestamp(),
                    expires_at = statement_timestamp()
                        + INTERVAL '168 hours'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertUnissuedDraft();
    }

    // ==========================================
    // TEST 9: MODIFY ISSUANCE TIMESTAMP
    // ==========================================

    @Test
    void shouldRejectChangingIssuedAt() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET issued_at = issued_at
                    + INTERVAL '1 second'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());
    }

    // ==========================================
    // TEST 10: EXTEND EXPIRATION DEADLINE
    // ==========================================

    @Test
    void shouldRejectExtendingExpiration() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET expires_at = expires_at
                    + INTERVAL '24 hours'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());
    }

    // ==========================================
    // TEST 11: SHORTEN EXPIRATION DEADLINE
    // ==========================================

    @Test
    void shouldRejectShorteningExpiration() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET expires_at = expires_at
                    - INTERVAL '24 hours'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());
    }

    // ==========================================
    // TEST 12: REMOVE ISSUANCE TIMESTAMP
    // ==========================================

    @Test
    void shouldRejectRemovingIssuedAt() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET issued_at = NULL
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());
    }

    // ==========================================
    // TEST 13: REMOVE EXPIRATION TIMESTAMP
    // ==========================================

    @Test
    void shouldRejectRemovingExpiresAt() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET expires_at = NULL
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());
    }

    // ==========================================
    // TEST 14: REMOVE BOTH TIMESTAMPS
    // ==========================================

    @Test
    void shouldRejectRemovingBothTimestamps() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET issued_at = NULL,
                    expires_at = NULL
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 15: ACCEPTANCE PRESERVES TIMESTAMPS
    // ==========================================

    @Test
    void shouldPreserveTimestampsDuringAcceptance() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        transitionTo("ACCEPTED");

        assertPreservedValidity(
                original,
                "ACCEPTED"
        );

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 16: ACCEPTANCE CANNOT CHANGE DEADLINE
    // ==========================================

    @Test
    void shouldRejectTimestampChangesDuringAcceptance() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ACCEPTED',
                    expires_at = expires_at
                        + INTERVAL '24 hours'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 17: EXPIRATION PRESERVES TIMESTAMPS
    // V23-COMPATIBLE FIXTURE
    // ==========================================

    @Test
    void shouldPreserveTimestampsDuringExpiration() {

        issueOverdueOffer();

        ValiditySnapshot original = readValidity();

        assertEquals("ISSUED", original.status());

        assertNotNull(original.issuedAt());

        assertNotNull(original.expiresAt());

        assertFalse(
                databaseTime().isBefore(
                        original.expiresAt()
                ),
                "Offer must be overdue before expiration"
        );

        transitionTo("EXPIRED");

        assertPreservedValidity(
                original,
                "EXPIRED"
        );

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 18: ISSUED OFFER WITHDRAWAL
    // ==========================================

    @Test
    void shouldPreserveTimestampsDuringWithdrawal() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        transitionTo("WITHDRAWN");

        assertPreservedValidity(
                original,
                "WITHDRAWN"
        );

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 19: DRAFT WITHDRAWAL
    // ==========================================

    @Test
    void shouldAllowDraftWithdrawalWithoutTimestamps() {

        transitionTo("WITHDRAWN");

        ValiditySnapshot snapshot = readValidity();

        assertEquals(
                "WITHDRAWN",
                snapshot.status()
        );

        assertNull(snapshot.issuedAt());

        assertNull(snapshot.expiresAt());

        assertFinancialIntegrity();
    }

    // ==========================================
    // TEST 20: WITHDRAWAL CANNOT CHANGE TIMESTAMPS
    // ==========================================

    @Test
    void shouldRejectTimestampChangesDuringWithdrawal() {

        issueOffer();

        ValiditySnapshot original = readValidity();

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'WITHDRAWN',
                    expires_at = expires_at
                        + INTERVAL '24 hours'
                WHERE id = ?
                """,
                IMMUTABILITY_ERROR
        );

        assertEquals(original, readValidity());

        assertFinancialIntegrity();
    }

    // ==========================================
    // STANDARD ISSUANCE
    // ==========================================

    private void issueOffer() {

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = statement_timestamp(),
                    expires_at = statement_timestamp()
                        + INTERVAL '168 hours'
                WHERE id = ?
                  AND status = 'DRAFT'
                """,
                offerId
        );

        assertEquals(1, updated);

        ValiditySnapshot snapshot = readValidity();

        assertEquals(
                "ISSUED",
                snapshot.status()
        );

        assertNotNull(snapshot.issuedAt());

        assertNotNull(snapshot.expiresAt());
    }

    // ==========================================
    // OVERDUE ISSUANCE FIXTURE
    // ==========================================

    private void issueOverdueOffer() {

        assertUnissuedDraft();

        // Creation: 10 days ago.
        // Issuance: 9 days ago.
        // Deadline: 2 days ago.
        //
        // Contractual validity remains 7 days.

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = created_at
                        + INTERVAL '24 hours',
                    expires_at = created_at
                        + INTERVAL '192 hours'
                WHERE id = ?
                  AND status = 'DRAFT'
                """,
                offerId
        );

        assertEquals(1, updated);

        ValiditySnapshot snapshot = readValidity();

        assertEquals("ISSUED", snapshot.status());

        assertNotNull(snapshot.createdAt());

        assertNotNull(snapshot.issuedAt());

        assertNotNull(snapshot.expiresAt());

        assertFalse(
                snapshot.issuedAt()
                        .isBefore(snapshot.createdAt())
        );

        assertEquals(
                Duration.ofDays(7),
                Duration.between(
                        snapshot.issuedAt(),
                        snapshot.expiresAt()
                )
        );

        assertFalse(
                databaseTime().isBefore(
                        snapshot.expiresAt()
                )
        );

        assertFinancialIntegrity();
    }

    private OffsetDateTime databaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) ->
                        rs.getObject(
                                1,
                                OffsetDateTime.class
                        )
        );
    }

    // ==========================================
    // DIRECT DATABASE TRANSITION
    // ==========================================

    private void transitionTo(String status) {

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = ?
                WHERE id = ?
                """,
                status,
                offerId
        );

        assertEquals(1, updated);

        assertEquals(
                status,
                readValidity().status()
        );
    }

    // ==========================================
    // VALIDITY SNAPSHOT
    // ==========================================

    private record ValiditySnapshot(
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private ValiditySnapshot readValidity() {

        return jdbcTemplate.queryForObject(
                """
                SELECT status,
                       created_at,
                       issued_at,
                       expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new ValiditySnapshot(
                        rs.getString("status"),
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

    private void assertUnissuedDraft() {

        ValiditySnapshot snapshot = readValidity();

        assertNotNull(snapshot);

        assertEquals(
                "DRAFT",
                snapshot.status()
        );

        assertNotNull(snapshot.createdAt());

        assertNull(snapshot.issuedAt());

        assertNull(snapshot.expiresAt());
    }

    private void assertPreservedValidity(
            ValiditySnapshot original,
            String expectedStatus) {

        ValiditySnapshot current = readValidity();

        assertEquals(
                expectedStatus,
                current.status()
        );

        assertEquals(
                original.createdAt(),
                current.createdAt()
        );

        assertEquals(
                original.issuedAt(),
                current.issuedAt()
        );

        assertEquals(
                original.expiresAt(),
                current.expiresAt()
        );
    }

    // ==========================================
    // DATABASE REJECTION VERIFICATION
    // ==========================================

    private void assertRejected(
            String sql,
            String expectedMessage) {

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        try (PreparedStatement statement =
                                     connection.prepareStatement(sql)) {

                            statement.setObject(
                                    1,
                                    offerId
                            );

                            SQLException exception =
                                    assertThrows(
                                            SQLException.class,
                                            statement::executeUpdate
                                    );

                            assertEquals(
                                    "23514",
                                    exception.getSQLState()
                            );

                            assertTrue(
                                    exception.getMessage()
                                            .contains(expectedMessage),
                                    exception.getMessage()
                            );

                            System.out.println(
                                    "VALIDITY PROTECTION VERIFIED: "
                                            + expectedMessage
                            );
                        }

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(savepoint);
                    }

                    return null;
                }
        );
    }

    // ==========================================
    // FINANCIAL INTEGRITY
    // ==========================================

    private void assertFinancialIntegrity() {

        jdbcTemplate.queryForObject(
                """
                SELECT principal_amount,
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
                expected.compareTo(actual)
        );
    }
}
