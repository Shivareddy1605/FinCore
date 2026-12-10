
package com.fincore.api;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.service.LoanCalculationService;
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
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferDatabaseDeadlineTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String DEADLINE_ERROR =
            "Loan offer acceptance deadline has expired";

    private static final String DEADLINE_CONSTRAINT =
            "chk_loan_offer_acceptance_deadline";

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

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "database-deadline-"
                        + borrowerId
                        + "@example.com"
        );

        borrower.setPasswordHash("test-password-hash");

        borrower.setRole("BORROWER");

        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        applicationId = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Database acceptance deadline verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);
    }

    // ==========================================
    // TEST 1: V22 MIGRATION IS INSTALLED
    // ==========================================

    @Test
    void acceptanceDeadlineMigrationMustBeInstalled() {

        Boolean installed =
                jdbcTemplate.queryForObject(
                        """
                        SELECT EXISTS (
                            SELECT 1
                            FROM flyway_schema_history
                            WHERE version = '22'
                              AND success = TRUE
                        )
                        """,
                        Boolean.class
                );

        assertEquals(Boolean.TRUE, installed);
    }

    // ==========================================
    // TEST 2: DEADLINE TRIGGER IS ENABLED
    // ==========================================

    @Test
    void acceptanceDeadlineTriggerMustBeEnabled() {

        Boolean enabled =
                jdbcTemplate.queryForObject(
                        """
                        SELECT EXISTS (
                            SELECT 1
                            FROM pg_trigger
                            WHERE tgrelid =
                                'public.loan_offers'::regclass
                              AND tgname =
                                'trg_zzz_enforce_loan_offer_acceptance_deadline'
                              AND tgenabled IN ('O', 'A')
                              AND NOT tgisinternal
                        )
                        """,
                        Boolean.class
                );

        assertEquals(Boolean.TRUE, enabled);
    }

    // ==========================================
    // TEST 3: ACCEPTANCE BEFORE DEADLINE
    // ==========================================

    @Test
    void databaseAllowsAcceptanceBeforeDeadline() {

        UUID offerId = createIssuedOffer(false);

        OfferSnapshot original =
                readOffer(offerId);

        assertTrue(
                databaseTime().isBefore(
                        original.expiresAt()
                )
        );

        transitionTo(
                offerId,
                "ACCEPTED"
        );

        assertTransitionPreservedContract(
                original,
                readOffer(offerId),
                "ACCEPTED"
        );
    }

    // ==========================================
    // TEST 4: ACCEPTANCE AFTER DEADLINE
    // ==========================================

    @Test
    void databaseRejectsAcceptanceAfterDeadline() {

        UUID offerId = createIssuedOffer(true);

        assertDeadlineRejected(offerId);
    }

    // ==========================================
    // TEST 5: OFFER STATUS REMAINS ISSUED
    // ==========================================

    @Test
    void rejectedAcceptancePreservesIssuedStatus() {

        UUID offerId = createIssuedOffer(true);

        assertDeadlineRejected(offerId);

        assertEquals(
                "ISSUED",
                readOffer(offerId).status()
        );
    }

    // ==========================================
    // TEST 6: VALIDITY TIMESTAMPS ARE PRESERVED
    // ==========================================

    @Test
    void rejectedAcceptancePreservesValidityTimestamps() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        assertDeadlineRejected(offerId);

        OfferSnapshot current =
                readOffer(offerId);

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
    // TEST 7: FINANCIAL TERMS ARE PRESERVED
    // ==========================================

    @Test
    void rejectedAcceptancePreservesFinancialTerms() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        assertDeadlineRejected(offerId);

        assertEquals(
                original,
                readOffer(offerId)
        );
    }

    // ==========================================
    // TEST 8: REPAYMENT SCHEDULE IS PRESERVED
    // ==========================================

    @Test
    void rejectedAcceptancePreservesRepaymentSchedule() {

        UUID offerId = createIssuedOffer(true);

        ScheduleSnapshot original =
                readSchedule(offerId);

        assertEquals(
                (long) TENURE,
                original.installments()
        );

        assertDeadlineRejected(offerId);

        assertEquals(
                original,
                readSchedule(offerId)
        );
    }

    // ==========================================
    // TEST 9: NO ACCEPTANCE AUDIT ON REJECTION
    // ==========================================

    @Test
    void rejectedAcceptanceDoesNotCreateAudit() {

        UUID offerId = createIssuedOffer(true);

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );

        assertDeadlineRejected(offerId);

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // TEST 10: DEADLINE DOES NOT BLOCK EXPIRATION
    // ==========================================

    @Test
    void expiredOfferCanTransitionToExpired() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        transitionTo(
                offerId,
                "EXPIRED"
        );

        assertTransitionPreservedContract(
                original,
                readOffer(offerId),
                "EXPIRED"
        );
    }

    // ==========================================
    // TEST 11: DEADLINE DOES NOT BLOCK WITHDRAWAL
    // ==========================================

    @Test
    void expiredOfferCanTransitionToWithdrawn() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        transitionTo(
                offerId,
                "WITHDRAWN"
        );

        assertTransitionPreservedContract(
                original,
                readOffer(offerId),
                "WITHDRAWN"
        );
    }

    // ==========================================
    // TEST 12: REPEATED REJECTION IS SAFE
    // ==========================================

    @Test
    void repeatedExpiredAcceptanceRemainsRejected() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        assertDeadlineRejected(offerId);

        assertDeadlineRejected(offerId);

        assertEquals(
                original,
                readOffer(offerId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // TEST 13: V21 STILL PROTECTS DEADLINES
    // ==========================================

    @Test
    void expiredOfferCannotBeAcceptedByExtendingDeadline() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        SQLException exception = executeRejectedUpdate(
                """
                UPDATE loan_offers
                SET status = 'ACCEPTED',
                    expires_at = statement_timestamp()
                        + INTERVAL '168 hours'
                WHERE id = ?
                """,
                offerId
        );

        assertEquals(
                "23514",
                exception.getSQLState()
        );

        assertTrue(
                exception.getMessage().contains(
                        "Loan offer validity timestamps cannot be modified"
                ),
                exception.getMessage()
        );

        assertEquals(
                original,
                readOffer(offerId)
        );
    }

    // ==========================================
    // TEST 14: V21 PREVENTS DEADLINE REMOVAL
    // ==========================================

    @Test
    void expiredOfferCannotBeAcceptedByRemovingDeadline() {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        SQLException exception = executeRejectedUpdate(
                """
                UPDATE loan_offers
                SET status = 'ACCEPTED',
                    expires_at = NULL
                WHERE id = ?
                """,
                offerId
        );

        assertEquals(
                "23514",
                exception.getSQLState()
        );

        assertTrue(
                exception.getMessage().contains(
                        "Loan offer validity timestamps cannot be modified"
                ),
                exception.getMessage()
        );

        assertEquals(
                original,
                readOffer(offerId)
        );
    }

    // ==========================================
    // HISTORICAL TEST FIXTURE
    // ==========================================

    private UUID createIssuedOffer(boolean expired) {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime currentTime =
                databaseTime();

        OffsetDateTime createdAt = expired
                ? currentTime.minusDays(10)
                : currentTime.minusHours(1);

        OffsetDateTime issuedAt = expired
                ? currentTime.minusDays(9)
                : currentTime;

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        // Assign the original creation timestamp
        // before repayment schedule construction.

        int inserted = jdbcTemplate.update(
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
                    ?
                )
                """,
                offerId,
                applicationId,
                1,
                calculation.principalAmount(),
                calculation.annualInterestRate(),
                calculation.tenureMonths(),
                calculation.totalInterest(),
                calculation.totalRepayment(),
                createdAt
        );

        assertEquals(1, inserted);

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    issued_at = ?,
                    expires_at = ?
                WHERE id = ?
                  AND status = 'DRAFT'
                """,
                issuedAt,
                expiresAt,
                offerId
        );

        assertEquals(1, updated);

        OfferSnapshot snapshot =
                readOffer(offerId);

        assertEquals(
                "ISSUED",
                snapshot.status()
        );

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
                expired,
                !databaseTime().isBefore(
                        snapshot.expiresAt()
                )
        );

        assertEquals(
                (long) TENURE,
                readSchedule(offerId).installments()
        );

        return offerId;
    }

    // ==========================================
    // DIRECT DATABASE TRANSITION
    // ==========================================

    private void transitionTo(
            UUID offerId,
            String status) {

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
                readOffer(offerId).status()
        );
    }

    // ==========================================
    // DEADLINE REJECTION VERIFICATION
    // ==========================================

    private void assertDeadlineRejected(
            UUID offerId) {

        OfferSnapshot original =
                readOffer(offerId);

        assertEquals(
                "ISSUED",
                original.status()
        );

        assertFalse(
                databaseTime().isBefore(
                        original.expiresAt()
                )
        );

        SQLException exception = executeRejectedUpdate(
                """
                UPDATE loan_offers
                SET status = 'ACCEPTED'
                WHERE id = ?
                """,
                offerId
        );

        assertEquals(
                "23514",
                exception.getSQLState(),
                exception.getMessage()
        );

        assertTrue(
                exception.getMessage()
                        .contains(DEADLINE_ERROR),
                exception.getMessage()
        );

        assertInstanceOf(
                org.postgresql.util.PSQLException.class,
                exception
        );

        org.postgresql.util.PSQLException pgException =
                (org.postgresql.util.PSQLException)
                        exception;

        assertNotNull(
                pgException.getServerErrorMessage()
        );

        assertEquals(
                DEADLINE_CONSTRAINT,
                pgException.getServerErrorMessage()
                        .getConstraint()
        );

        assertEquals(
                original,
                readOffer(offerId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // SAVEPOINT-BASED SQL REJECTION
    // ==========================================

    private SQLException executeRejectedUpdate(
            String sql,
            UUID offerId) {

        return jdbcTemplate.execute(
                (ConnectionCallback<SQLException>)
                        connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        try (PreparedStatement statement =
                                     connection.prepareStatement(sql)) {

                            statement.setObject(
                                    1,
                                    offerId
                            );

                            return assertThrows(
                                    SQLException.class,
                                    statement::executeUpdate
                            );
                        }

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint
                        );
                    }
                }
        );
    }

    // ==========================================
    // OFFER SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            BigDecimal principal,
            BigDecimal annualRate,
            int tenure,
            BigDecimal totalInterest,
            BigDecimal totalRepayment,
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private OfferSnapshot readOffer(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT status,
                       principal_amount,
                       annual_interest_rate,
                       tenure_months,
                       total_interest,
                       total_repayment,
                       created_at,
                       issued_at,
                       expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new OfferSnapshot(
                        rs.getString("status"),
                        rs.getBigDecimal(
                                "principal_amount"),
                        rs.getBigDecimal(
                                "annual_interest_rate"),
                        rs.getInt("tenure_months"),
                        rs.getBigDecimal(
                                "total_interest"),
                        rs.getBigDecimal(
                                "total_repayment"),
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class),
                        rs.getObject(
                                "issued_at",
                                OffsetDateTime.class),
                        rs.getObject(
                                "expires_at",
                                OffsetDateTime.class)
                ),
                offerId
        );
    }

    private void assertTransitionPreservedContract(
            OfferSnapshot original,
            OfferSnapshot current,
            String expectedStatus) {

        assertEquals(
                expectedStatus,
                current.status()
        );

        assertEquals(
                new OfferSnapshot(
                        expectedStatus,
                        original.principal(),
                        original.annualRate(),
                        original.tenure(),
                        original.totalInterest(),
                        original.totalRepayment(),
                        original.createdAt(),
                        original.issuedAt(),
                        original.expiresAt()
                ),
                current
        );
    }

    // ==========================================
    // REPAYMENT SCHEDULE SNAPSHOT
    // ==========================================

    private record ScheduleSnapshot(
            long installments,
            BigDecimal principal,
            BigDecimal interest,
            BigDecimal repayment) {
    }

    private ScheduleSnapshot readSchedule(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT
                    COUNT(*) AS installments,
                    SUM(principal_amount) AS principal,
                    SUM(interest_amount) AS interest,
                    SUM(installment_amount) AS repayment
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                (rs, rowNum) -> new ScheduleSnapshot(
                        rs.getLong("installments"),
                        rs.getBigDecimal("principal"),
                        rs.getBigDecimal("interest"),
                        rs.getBigDecimal("repayment")
                ),
                offerId
        );
    }

    // ==========================================
    // DATABASE CLOCK AND AUDIT
    // ==========================================

    private OffsetDateTime databaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) -> rs.getObject(
                        1,
                        OffsetDateTime.class
                )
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
// V23: EXPIRATION DEADLINE PROTECTION
// ==========================================

private static final String EXPIRATION_DEADLINE_ERROR =
        "Loan offer expiration deadline has not been reached";

private static final String EXPIRATION_DEADLINE_CONSTRAINT =
        "chk_loan_offer_expiration_deadline";

private static final String VALIDITY_IMMUTABILITY_ERROR =
        "Loan offer validity timestamps cannot be modified";


// ==========================================
// TEST 15: V23 MIGRATION IS INSTALLED
// ==========================================

@Test
void expirationDeadlineMigrationMustBeInstalled() {

    Boolean installed =
            jdbcTemplate.queryForObject(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM flyway_schema_history
                        WHERE version = '23'
                          AND success = TRUE
                    )
                    """,
                    Boolean.class
            );

    assertEquals(Boolean.TRUE, installed);
}


// ==========================================
// TEST 16: EXPIRATION TRIGGER IS ENABLED
// ==========================================

@Test
void expirationDeadlineTriggerMustBeEnabled() {

    Boolean enabled =
            jdbcTemplate.queryForObject(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_trigger
                        WHERE tgrelid =
                            'public.loan_offers'::regclass
                          AND tgname =
                            'trg_zzz_enforce_loan_offer_expiration_deadline'
                          AND tgenabled IN ('O', 'A')
                          AND NOT tgisinternal
                    )
                    """,
                    Boolean.class
            );

    assertEquals(Boolean.TRUE, enabled);
}


// ==========================================
// TEST 17: PREMATURE EXPIRATION IS REJECTED
// ==========================================

@Test
void databaseRejectsExpirationBeforeDeadline() {

    UUID offerId = createIssuedOffer(false);

    assertExpirationDeadlineRejected(offerId);
}


// ==========================================
// TEST 18: STATUS REMAINS ISSUED
// ==========================================

@Test
void rejectedExpirationPreservesIssuedStatus() {

    UUID offerId = createIssuedOffer(false);

    assertExpirationDeadlineRejected(offerId);

    assertEquals(
            "ISSUED",
            readOffer(offerId).status()
    );
}


// ==========================================
// TEST 19: VALIDITY TIMESTAMPS PRESERVED
// ==========================================

@Test
void rejectedExpirationPreservesValidityTimestamps() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    assertExpirationDeadlineRejected(offerId);

    OfferSnapshot current = readOffer(offerId);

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
// TEST 20: FINANCIAL TERMS PRESERVED
// ==========================================

@Test
void rejectedExpirationPreservesFinancialTerms() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    assertExpirationDeadlineRejected(offerId);

    assertEquals(
            original,
            readOffer(offerId)
    );
}


// ==========================================
// TEST 21: REPAYMENT SCHEDULE PRESERVED
// ==========================================

@Test
void rejectedExpirationPreservesRepaymentSchedule() {

    UUID offerId = createIssuedOffer(false);

    var original = readCompleteSchedule(offerId);

    assertEquals(TENURE, original.size());

    assertExpirationDeadlineRejected(offerId);

    assertEquals(
            original,
            readCompleteSchedule(offerId)
    );
}


// ==========================================
// TEST 22: AUDIT HISTORY PRESERVED
// ==========================================

@Test
void rejectedExpirationPreservesAuditHistory() {

    UUID offerId = createIssuedOffer(false);

    var original = readCompleteAuditHistory(offerId);

    assertExpirationDeadlineRejected(offerId);

    assertEquals(
            original,
            readCompleteAuditHistory(offerId)
    );

    assertEquals(
            0L,
            expirationAuditCount(offerId)
    );
}


// ==========================================
// TEST 23: ACTIVE SLOT REMAINS OCCUPIED
// ==========================================

@Test
void rejectedExpirationDoesNotReleaseActiveSlot() {

    UUID offerId = createIssuedOffer(false);

    assertEquals(1L, expirationActiveOfferCount());

    assertExpirationDeadlineRejected(offerId);

    assertEquals(1L, expirationActiveOfferCount());

    assertEquals(
            "ISSUED",
            readOffer(offerId).status()
    );
}


// ==========================================
// TEST 24: REPEATED EXPIRATION REJECTION
// ==========================================

@Test
void repeatedPrematureExpirationRemainsRejected() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    assertExpirationDeadlineRejected(offerId);

    assertExpirationDeadlineRejected(offerId);

    assertEquals(
            original,
            readOffer(offerId)
    );

    assertEquals(
            0L,
            expirationAuditCount(offerId)
    );

    assertEquals(1L, expirationActiveOfferCount());
}


// ==========================================
// TEST 25: OVERDUE EXPIRATION IS ALLOWED
// ==========================================

@Test
void databaseAllowsExpirationAfterDeadline() {

    UUID offerId = createIssuedOffer(true);

    OfferSnapshot original = readOffer(offerId);

    assertFalse(
            databaseTime().isBefore(
                    original.expiresAt()
            )
    );

    transitionTo(offerId, "EXPIRED");

    assertTransitionPreservedContract(
            original,
            readOffer(offerId),
            "EXPIRED"
    );
}


// ==========================================
// TEST 26: VALID EXPIRATION RELEASES SLOT
// ==========================================

@Test
void validExpirationReleasesActiveSlot() {

    UUID offerId = createIssuedOffer(true);

    assertEquals(1L, expirationActiveOfferCount());

    transitionTo(offerId, "EXPIRED");

    assertEquals(0L, expirationActiveOfferCount());

    assertEquals(
            "EXPIRED",
            readOffer(offerId).status()
    );
}


// ==========================================
// TEST 27: VALID EXPIRATION PRESERVES SCHEDULE
// ==========================================

@Test
void validExpirationPreservesRepaymentSchedule() {

    UUID offerId = createIssuedOffer(true);

    var original = readCompleteSchedule(offerId);

    assertEquals(TENURE, original.size());

    transitionTo(offerId, "EXPIRED");

    assertEquals(
            original,
            readCompleteSchedule(offerId)
    );
}


// ==========================================
// TEST 28: PREVENT SHORTENING THE DEADLINE
// ==========================================

@Test
void offerCannotExpireByShorteningDeadline() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    SQLException exception = executeRejectedUpdate(
            """
            UPDATE loan_offers
            SET status = 'EXPIRED',
                expires_at = issued_at
                    + INTERVAL '1 second'
            WHERE id = ?
            """,
            offerId
    );

    assertValidityMutationRejected(exception);

    assertEquals(
            original,
            readOffer(offerId)
    );

    assertEquals(1L, expirationActiveOfferCount());
}


// ==========================================
// TEST 29: PREVENT REMOVING THE DEADLINE
// ==========================================

@Test
void offerCannotExpireByRemovingDeadline() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    SQLException exception = executeRejectedUpdate(
            """
            UPDATE loan_offers
            SET status = 'EXPIRED',
                expires_at = NULL
            WHERE id = ?
            """,
            offerId
    );

    assertValidityMutationRejected(exception);

    assertEquals(
            original,
            readOffer(offerId)
    );

    assertEquals(1L, expirationActiveOfferCount());
}


// ==========================================
// TEST 30: OVERDUE EXPIRATION CANNOT ALTER
//          CONTRACTUAL TIMESTAMPS
// ==========================================

@Test
void overdueExpirationCannotModifyValidityTimestamps() {

    UUID offerId = createIssuedOffer(true);

    OfferSnapshot original = readOffer(offerId);

    SQLException exception = executeRejectedUpdate(
            """
            UPDATE loan_offers
            SET status = 'EXPIRED',
                expires_at = expires_at
                    - INTERVAL '24 hours'
            WHERE id = ?
            """,
            offerId
    );

    assertValidityMutationRejected(exception);

    assertEquals(
            original,
            readOffer(offerId)
    );

    assertEquals(1L, expirationActiveOfferCount());
}


// ==========================================
// TEST 31: ACCEPTANCE REMAINS UNAFFECTED
// ==========================================

@Test
void validAcceptanceRemainsPossibleAfterRejectedExpiration() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    assertExpirationDeadlineRejected(offerId);

    transitionTo(offerId, "ACCEPTED");

    assertTransitionPreservedContract(
            original,
            readOffer(offerId),
            "ACCEPTED"
    );

    assertEquals(1L, expirationActiveOfferCount());
}


// ==========================================
// TEST 32: WITHDRAWAL REMAINS UNAFFECTED
// ==========================================

@Test
void validWithdrawalRemainsPossibleAfterRejectedExpiration() {

    UUID offerId = createIssuedOffer(false);

    OfferSnapshot original = readOffer(offerId);

    assertExpirationDeadlineRejected(offerId);

    transitionTo(offerId, "WITHDRAWN");

    assertTransitionPreservedContract(
            original,
            readOffer(offerId),
            "WITHDRAWN"
    );

    assertEquals(0L, expirationActiveOfferCount());
}


// ==========================================
// EXPIRATION REJECTION VERIFICATION
// ==========================================

private void assertExpirationDeadlineRejected(
        UUID offerId) {

    OfferSnapshot original = readOffer(offerId);

    var originalSchedule =
            readCompleteSchedule(offerId);

    var originalAudits =
            readCompleteAuditHistory(offerId);

    long originalActiveCount =
            expirationActiveOfferCount();

    String originalApplicationStatus =
            expirationApplicationStatus();

    assertEquals("ISSUED", original.status());

    assertNotNull(original.expiresAt());

    assertTrue(
            databaseTime().isBefore(
                    original.expiresAt()
            ),
            "Offer must not be overdue"
    );

    SQLException exception = executeRejectedUpdate(
            """
            UPDATE loan_offers
            SET status = 'EXPIRED'
            WHERE id = ?
            """,
            offerId
    );

    assertEquals(
            "23514",
            exception.getSQLState(),
            exception.getMessage()
    );

    assertTrue(
            exception.getMessage()
                    .contains(EXPIRATION_DEADLINE_ERROR),
            exception.getMessage()
    );

    org.postgresql.util.PSQLException pgException =
            assertInstanceOf(
                    org.postgresql.util.PSQLException.class,
                    exception
            );

    assertNotNull(
            pgException.getServerErrorMessage()
    );

    assertEquals(
            EXPIRATION_DEADLINE_CONSTRAINT,
            pgException.getServerErrorMessage()
                    .getConstraint()
    );

    assertEquals(
            original,
            readOffer(offerId)
    );

    assertEquals(
            originalSchedule,
            readCompleteSchedule(offerId)
    );

    assertEquals(
            originalAudits,
            readCompleteAuditHistory(offerId)
    );

    assertEquals(
            originalActiveCount,
            expirationActiveOfferCount()
    );

    assertEquals(
            originalApplicationStatus,
            expirationApplicationStatus()
    );

    assertEquals(
            0L,
            expirationAuditCount(offerId)
    );

    assertEquals(
            0L,
            acceptanceAuditCount(offerId)
    );
}


// ==========================================
// VALIDITY IMMUTABILITY VERIFICATION
// ==========================================

private void assertValidityMutationRejected(
        SQLException exception) {

    assertEquals(
            "23514",
            exception.getSQLState(),
            exception.getMessage()
    );

    assertTrue(
            exception.getMessage()
                    .contains(VALIDITY_IMMUTABILITY_ERROR),
            exception.getMessage()
    );
}


// ==========================================
// COMPLETE SCHEDULE SNAPSHOT
// ==========================================

private java.util.List<java.util.Map<String, Object>>
        readCompleteSchedule(UUID offerId) {

    return jdbcTemplate.queryForList(
            """
            SELECT *
            FROM loan_offer_repayment_schedule
            WHERE offer_id = ?
            ORDER BY installment_number
            """,
            offerId
    );
}


// ==========================================
// COMPLETE AUDIT SNAPSHOT
// ==========================================

private java.util.List<java.util.Map<String, Object>>
        readCompleteAuditHistory(UUID offerId) {

    return jdbcTemplate.queryForList(
            """
            SELECT *
            FROM loan_offer_audit
            WHERE offer_id = ?
            ORDER BY performed_at, id
            """,
            offerId
    );
}


// ==========================================
// EXPIRATION AUDIT COUNT
// ==========================================

private long expirationAuditCount(UUID offerId) {

    Long count = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*)
            FROM loan_offer_audit
            WHERE offer_id = ?
              AND action = 'EXPIRED'
            """,
            Long.class,
            offerId
    );

    assertNotNull(count);

    return count;
}


// ==========================================
// ACTIVE OFFER COUNT
// ==========================================

private long expirationActiveOfferCount() {

    Long count = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*)
            FROM loan_offers
            WHERE application_id = ?
              AND status IN ('ISSUED', 'ACCEPTED')
            """,
            Long.class,
            applicationId
    );

    assertNotNull(count);

    return count;
}


// ==========================================
// APPLICATION STATUS VERIFICATION
// ==========================================

private String expirationApplicationStatus() {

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

}
