
package com.fincore.api;

import com.fincore.api.dto.LoanCalculationResult;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferService;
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
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferActiveUniquenessTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID staffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String INDEX_NAME =
            "uq_loan_offers_single_active_offer";

    private static final String ISSUE_SQL = """
            UPDATE loan_offers
            SET status = ?,
                issued_at = statement_timestamp(),
                expires_at = statement_timestamp()
                    + INTERVAL '168 hours'
            WHERE id = ?
            """;

    private static final String STATUS_UPDATE_SQL = """
            UPDATE loan_offers
            SET status = ?
            WHERE id = ?
            """;

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrowerId = createUser("BORROWER");

        staffId = createUser("OPERATIONS");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: VERIFY DATABASE INDEX EXISTS
    // ==========================================

    @Test
    void singleActiveOfferUniqueIndexMustExist() {

        Boolean validIndex =
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            i.indisunique
                            AND i.indisvalid
                            AND i.indisready
                            AND i.indpred IS NOT NULL
                        FROM pg_index i
                        JOIN pg_class c
                            ON c.oid = i.indexrelid
                        JOIN pg_namespace n
                            ON n.oid = c.relnamespace
                        WHERE c.relname = ?
                          AND n.nspname = 'public'
                          AND i.indrelid =
                              'public.loan_offers'::regclass
                        """,
                        Boolean.class,
                        INDEX_NAME
                );

        assertEquals(Boolean.TRUE, validIndex);
    }

    // ==========================================
    // TEST 2: MULTIPLE DRAFTS ARE ALLOWED
    // ==========================================

    @Test
    void multipleDraftOffersAreAllowed() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        LoanOffer third = createDraft(applicationId);

        assertEquals(
                "DRAFT",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(third.getId())
        );

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        assertEquals(1, first.getVersion());

        assertEquals(2, second.getVersion());

        assertEquals(3, third.getVersion());

        assertNoValidityTimestamps(first.getId());

        assertNoValidityTimestamps(second.getId());

        assertNoValidityTimestamps(third.getId());
    }

    // ==========================================
    // TEST 3: ONE ISSUED + ONE DRAFT
    // ==========================================

    @Test
    void issuedOfferCanCoexistWithDraftOffer() {

        LoanOffer first = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        LoanOffer second = createDraft(applicationId);

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertValidIssuanceTimestamps(first.getId());

        assertNoValidityTimestamps(second.getId());
    }

    // ==========================================
    // TEST 4: TWO ISSUED OFFERS ARE REJECTED
    // ==========================================

    @Test
    void databaseRejectsSecondIssuedOffer() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        ValiditySnapshot originalValidity =
                readValidity(first.getId());

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());

        assertEquals(
                originalValidity,
                readValidity(first.getId())
        );

        assertNoValidityTimestamps(second.getId());
    }

    // ==========================================
    // TEST 5: ACCEPTED OFFER BLOCKS NEW ISSUANCE
    // ==========================================

    @Test
    void acceptedOfferBlocksAnotherIssuedOffer() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(first.getId(), "ACCEPTED");

        ValiditySnapshot originalValidity =
                readValidity(first.getId());

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "ACCEPTED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());

        assertEquals(
                originalValidity,
                readValidity(first.getId())
        );

        assertNoValidityTimestamps(second.getId());
    }

    // ==========================================
    // TEST 6: VALID ACCEPTANCE REMAINS POSSIBLE
    // ==========================================

    @Test
    void issuedOfferCanBecomeAccepted() {

        LoanOffer offer = createDraft(applicationId);

        updateStatus(offer.getId(), "ISSUED");

        ValiditySnapshot originalValidity =
                readValidity(offer.getId());

        updateStatus(offer.getId(), "ACCEPTED");

        assertEquals(
                "ACCEPTED",
                getStatus(offer.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(offer.getId());

        assertEquals(
                originalValidity,
                readValidity(offer.getId())
        );
    }

    // ==========================================
    // TEST 7: EXPIRED OFFER RELEASES ACTIVE SLOT
    // V23-COMPATIBLE FIXTURE
    // ==========================================

    @Test
    void expiredOfferAllowsAnotherVersionToBeIssued() {

        UUID firstOfferId =
                createOverdueIssuedOffer(applicationId);

        LoanOffer second = createDraft(applicationId);

        assertEquals(2, second.getVersion());

        ValiditySnapshot originalValidity =
                readValidity(firstOfferId);

        assertNotNull(originalValidity.expiresAt());

        assertFalse(
                databaseTime().isBefore(
                        originalValidity.expiresAt()
                )
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        // Verify the database rejects replacement
        // issuance while the overdue offer is
        // still in the ISSUED state.

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertNoValidityTimestamps(second.getId());

        // The deadline has already passed.
        // Execute a legitimate SQL expiration.

        updateStatus(firstOfferId, "EXPIRED");

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "EXPIRED",
                getStatus(firstOfferId)
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertEquals(
                originalValidity,
                readValidity(firstOfferId)
        );

        assertValidIssuanceTimestamps(second.getId());

        assertSchedulePreserved(firstOfferId);

        assertSchedulePreserved(second.getId());
    }

    // ==========================================
    // TEST 8: WITHDRAWN OFFER RELEASES ACTIVE SLOT
    // ==========================================

    @Test
    void withdrawnOfferAllowsAnotherVersionToBeIssued() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        ValiditySnapshot originalValidity =
                readValidity(first.getId());

        updateStatus(first.getId(), "WITHDRAWN");

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "WITHDRAWN",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertEquals(
                originalValidity,
                readValidity(first.getId())
        );

        assertValidIssuanceTimestamps(second.getId());
    }

    // ==========================================
    // TEST 9: DIFFERENT APPLICATIONS ARE INDEPENDENT
    // ==========================================

    @Test
    void differentApplicationsCanEachHaveIssuedOffer() {

        UUID secondApplicationId =
                createApplication();

        LoanOffer first =
                createDraft(applicationId);

        LoanOffer second =
                createDraft(secondApplicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertEquals(
                1L,
                activeOfferCount(secondApplicationId)
        );

        assertValidIssuanceTimestamps(first.getId());

        assertValidIssuanceTimestamps(second.getId());
    }

    // ==========================================
    // TEST 10: RECOVERY AFTER REJECTED ISSUANCE
    // ==========================================

    @Test
    void rejectedIssuanceCanSucceedAfterWithdrawal() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        ValiditySnapshot originalValidity =
                readValidity(first.getId());

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertNoValidityTimestamps(second.getId());

        updateStatus(first.getId(), "WITHDRAWN");

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "WITHDRAWN",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());

        assertEquals(
                originalValidity,
                readValidity(first.getId())
        );

        assertValidIssuanceTimestamps(second.getId());

        System.out.println();

        System.out.println(
                "=== SINGLE ACTIVE OFFER VERIFIED ==="
        );

        System.out.println(
                "Duplicate issuance: REJECTED"
        );

        System.out.println(
                "SQLSTATE: 23505"
        );

        System.out.println(
                "Previous offer: WITHDRAWN"
        );

        System.out.println(
                "Replacement offer: ISSUED"
        );

        System.out.println(
                "Active offers: 1"
        );

        System.out.println(
                "Repayment schedules: PRESERVED"
        );

        System.out.println(
                "Validity timestamps: VERIFIED"
        );

        System.out.println(
                "===================================="
        );
    }

    // ==========================================
    // OVERDUE OFFER FIXTURE
    // ==========================================

    private UUID createOverdueIssuedOffer(
            UUID targetApplicationId) {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime now = databaseTime();

        OffsetDateTime createdAt =
                now.minusDays(10);

        OffsetDateTime issuedAt =
                now.minusDays(9);

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        // Establish historical creation time before
        // constructing the immutable schedule.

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
                            ?
                        )
                        """,
                        offerId,
                        targetApplicationId,
                        1,
                        calculation.principalAmount(),
                        calculation.annualInterestRate(),
                        calculation.tenureMonths(),
                        calculation.totalInterest(),
                        calculation.totalRepayment(),
                        createdAt
                )
        );

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        assertNoValidityTimestamps(offerId);

        // Assign timestamps during the original
        // issuance transition, not afterwards.

        assertEquals(
                1,
                jdbcTemplate.update(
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
                )
        );

        assertEquals(
                "ISSUED",
                getStatus(offerId)
        );

        assertValidIssuanceTimestamps(offerId);

        ValiditySnapshot validity =
                readValidity(offerId);

        assertFalse(
                databaseTime().isBefore(
                        validity.expiresAt()
                ),
                "Expiration fixture must be overdue"
        );

        assertSchedulePreserved(offerId);

        assertEquals(
                1L,
                activeOfferCount(targetApplicationId)
        );

        return offerId;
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
    // DIRECT DATABASE OPERATIONS
    // ==========================================

    private String transitionSql(String status) {

        return "ISSUED".equals(status)
                ? ISSUE_SQL
                : STATUS_UPDATE_SQL;
    }

    private void updateStatus(
            UUID offerId,
            String status) {

        int updated = jdbcTemplate.update(
                transitionSql(status),
                status,
                offerId
        );

        assertEquals(1, updated);

        assertEquals(
                status,
                getStatus(offerId)
        );

        if ("ISSUED".equals(status)) {

            assertValidIssuanceTimestamps(offerId);
        }
    }

    // ==========================================
    // DATABASE UNIQUENESS VERIFICATION
    // ==========================================

    private void assertUniqueViolation(
            UUID offerId,
            String targetStatus) {

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        String originalStatus =
                getStatus(offerId);

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        SQLException exception =
                                assertThrows(
                                        SQLException.class,
                                        () -> {

                                            try (
                                                PreparedStatement statement =
                                                        connection.prepareStatement(
                                                                transitionSql(
                                                                        targetStatus
                                                                )
                                                        )
                                            ) {

                                                statement.setString(
                                                        1,
                                                        targetStatus
                                                );

                                                statement.setObject(
                                                        2,
                                                        offerId
                                                );

                                                statement.executeUpdate();
                                            }
                                        }
                                );

                        assertEquals(
                                "23505",
                                exception.getSQLState(),
                                exception.getMessage()
                        );

                        assertTrue(
                                exception.getMessage()
                                        .contains(INDEX_NAME),
                                exception.getMessage()
                        );

                        System.out.println(
                                "UNIQUENESS VERIFIED: "
                                        + exception.getSQLState()
                                        + " - "
                                        + INDEX_NAME
                        );

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint
                        );
                    }

                    return null;
                }
        );

        assertEquals(
                originalStatus,
                getStatus(offerId)
        );

        assertEquals(
                originalValidity,
                readValidity(offerId)
        );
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
                SELECT created_at,
                       issued_at,
                       expires_at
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

    private void assertNoValidityTimestamps(
            UUID offerId) {

        ValiditySnapshot snapshot =
                readValidity(offerId);

        assertNotNull(snapshot);

        assertNotNull(snapshot.createdAt());

        assertNull(snapshot.issuedAt());

        assertNull(snapshot.expiresAt());
    }

    private void assertValidIssuanceTimestamps(
            UUID offerId) {

        ValiditySnapshot snapshot =
                readValidity(offerId);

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
    // STATUS AND ACTIVE OFFER VERIFICATION
    // ==========================================

    private String getStatus(UUID offerId) {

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

    private long activeOfferCount(
            UUID targetApplicationId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offers
                WHERE application_id = ?
                  AND status IN ('ISSUED', 'ACCEPTED')
                """,
                Long.class,
                targetApplicationId
        );

        assertNotNull(count);

        return count;
    }

    // ==========================================
    // REPAYMENT SCHEDULE VERIFICATION
    // ==========================================

    private void assertSchedulePreserved(
            UUID offerId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                Long.class,
                offerId
        );

        assertNotNull(count);

        assertEquals(
                (long) TENURE,
                count.longValue()
        );

        BigDecimal principal =
                jdbcTemplate.queryForObject(
                        """
                        SELECT SUM(principal_amount)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        assertNotNull(principal);

        assertEquals(
                0,
                PRINCIPAL.compareTo(principal)
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "active-offer-uniqueness-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

        userRepository.saveAndFlush(user);

        return id;
    }

    private UUID createApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Active offer uniqueness verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft(
            UUID targetApplicationId) {

        return offerService.createDraft(
                staffId,
                targetApplicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }
}
