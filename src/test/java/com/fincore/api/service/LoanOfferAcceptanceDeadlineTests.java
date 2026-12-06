
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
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
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferAcceptanceDeadlineTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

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

    private static final String DEADLINE_ERROR =
            "Loan offer acceptance deadline has expired";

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
    // TEST 1: ACCEPTANCE BEFORE DEADLINE
    // ==========================================

    @Test
    void borrowerCanAcceptBeforeDeadline() {

        UUID offerId = createValidIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        assertTrue(
                databaseTime().isBefore(
                        original.expiresAt()
                )
        );

        LoanOffer accepted =
                offerService.acceptOffer(
                        borrowerId,
                        offerId
                );

        assertTrue(accepted.isAccepted());

        assertEquals(
                "ACCEPTED",
                readSnapshot(offerId).status()
        );

        assertEquals(
                1L,
                acceptanceAuditCount(offerId)
        );

        assertContractPreserved(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // TEST 2: ACCEPTANCE AFTER DEADLINE
    // ==========================================

    @Test
    void borrowerCannotAcceptAfterDeadline() {

        UUID offerId = createExpiredIssuedOffer();

        assertDeadlineRejected(offerId);
    }

    // ==========================================
    // TEST 3: REJECTION PRESERVES ISSUED STATUS
    // ==========================================

    @Test
    void expiredAcceptanceDoesNotChangeOfferStatus() {

        UUID offerId = createExpiredIssuedOffer();

        assertDeadlineRejected(offerId);

        assertEquals(
                "ISSUED",
                readSnapshot(offerId).status()
        );
    }

    // ==========================================
    // TEST 4: NO ACCEPTANCE AUDIT ON REJECTION
    // ==========================================

    @Test
    void expiredAcceptanceDoesNotCreateAudit() {

        UUID offerId = createExpiredIssuedOffer();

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
    // TEST 5: TIMESTAMPS REMAIN IMMUTABLE
    // ==========================================

    @Test
    void expiredAcceptancePreservesValidityTimestamps() {

        UUID offerId = createExpiredIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        assertDeadlineRejected(offerId);

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                original.issuedAt(),
                current.issuedAt()
        );

        assertEquals(
                original.expiresAt(),
                current.expiresAt()
        );

        assertEquals(
                original.createdAt(),
                current.createdAt()
        );
    }

    // ==========================================
    // TEST 6: FINANCIAL TERMS REMAIN UNCHANGED
    // ==========================================

    @Test
    void expiredAcceptancePreservesFinancialTerms() {

        UUID offerId = createExpiredIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        assertDeadlineRejected(offerId);

        assertContractPreserved(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // TEST 7: REPAYMENT SCHEDULE IS PRESERVED
    // ==========================================

    @Test
    void expiredAcceptancePreservesRepaymentSchedule() {

        UUID offerId = createExpiredIssuedOffer();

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
    // TEST 8: APPLICATION STATUS IS PRESERVED
    // ==========================================

    @Test
    void expiredAcceptanceDoesNotChangeApplication() {

        UUID offerId = createExpiredIssuedOffer();

        assertDeadlineRejected(offerId);

        assertEquals(
                "APPROVED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_applications
                        WHERE id = ?
                        """,
                        String.class,
                        applicationId
                )
        );
    }

    // ==========================================
    // TEST 9: OWNERSHIP PROTECTION
    // ==========================================

    @Test
    void anotherBorrowerCannotAcceptExpiredOffer() {

        UUID offerId = createExpiredIssuedOffer();

        UUID otherBorrower =
                createUser("BORROWER");

        OfferSnapshot original =
                readSnapshot(offerId);

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.acceptOffer(
                                otherBorrower,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // TEST 10: STAFF CANNOT ACCEPT EXPIRED OFFER
    // ==========================================

    @Test
    void staffCannotAcceptExpiredOffer() {

        UUID offerId = createExpiredIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.acceptOffer(
                                staffId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode()
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // TEST 11: NORMAL ISSUANCE AND ACCEPTANCE
    // ==========================================

    @Test
    void normallyIssuedOfferCanBeAccepted() {

        LoanOffer draft = createDraft();

        LoanOffer issued =
                offerService.issueOffer(
                        staffId,
                        draft.getId()
                );

        assertNotNull(issued.getIssuedAt());

        assertNotNull(issued.getExpiresAt());

        OfferSnapshot original =
                readSnapshot(issued.getId());

        LoanOffer accepted =
                offerService.acceptOffer(
                        borrowerId,
                        issued.getId()
                );

        assertTrue(accepted.isAccepted());

        assertEquals(
                1L,
                acceptanceAuditCount(issued.getId())
        );

        assertContractPreserved(
                original,
                readSnapshot(issued.getId())
        );
    }

    // ==========================================
    // TEST 12: DUPLICATE ACCEPTANCE PROTECTION
    // ==========================================

    @Test
    void acceptedOfferCannotBeAcceptedAgain() {

        UUID offerId = createValidIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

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
                "Only issued loan offers can be accepted",
                exception.getReason()
        );

        assertEquals(
                1L,
                acceptanceAuditCount(offerId)
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // VALID OFFER FIXTURE
    // ==========================================

    private UUID createValidIssuedOffer() {

        LoanOffer draft = createDraft();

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
                draft.getId()
        );

        assertEquals(1, updated);

        return draft.getId();
    }

    // ==========================================
    // CORRECTED EXPIRED OFFER FIXTURE
    // ==========================================

    private UUID createExpiredIssuedOffer() {

        UUID offerId = UUID.randomUUID();

        // Step 1: Calculate financially valid terms
        // using the existing calculation engine.

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        // Step 2: Insert the historical DRAFT with
        // its creation timestamp already assigned.
        //
        // No existing timestamp is modified.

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
                    statement_timestamp()
                        - INTERVAL '240 hours'
                )
                """,
                offerId,
                applicationId,
                1,
                calculation.principalAmount(),
                calculation.annualInterestRate(),
                calculation.tenureMonths(),
                calculation.totalInterest(),
                calculation.totalRepayment()
        );

        assertEquals(1, inserted);

        OfferSnapshot draft =
                readSnapshot(offerId);

        assertEquals("DRAFT", draft.status());

        assertNotNull(draft.createdAt());

        assertNull(draft.issuedAt());

        assertNull(draft.expiresAt());

        // Step 3: Generate the complete repayment
        // schedule using the existing backfill service.

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        ScheduleSnapshot schedule =
                readSchedule(offerId);

        assertEquals(
                (long) TENURE,
                schedule.installments()
        );

        assertEquals(
                0,
                calculation.principalAmount()
                        .compareTo(schedule.principal())
        );

        assertEquals(
                0,
                calculation.totalInterest()
                        .compareTo(schedule.interest())
        );

        assertEquals(
                0,
                calculation.totalRepayment()
                        .compareTo(schedule.repayment())
        );

        // Step 4: Assign historical validity
        // timestamps during the issuance transition.
        //
        // Created: 10 days ago
        // Issued:   9 days ago
        // Expired:  2 days ago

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

        // Step 5: Verify the fixture before testing
        // the actual acceptance service.

        OfferSnapshot snapshot =
                readSnapshot(offerId);

        assertEquals(
                "ISSUED",
                snapshot.status()
        );

        assertEquals(
                draft.createdAt(),
                snapshot.createdAt()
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

        assertTrue(
                snapshot.expiresAt()
                        .isBefore(databaseTime()),
                "Historical fixture must be expired"
        );

        assertEquals(
                schedule,
                readSchedule(offerId)
        );

        return offerId;
    }

    // ==========================================
    // REJECTION VERIFICATION
    // ==========================================

    private void assertDeadlineRejected(
            UUID offerId) {

        OfferSnapshot original =
                readSnapshot(offerId);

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
                DEADLINE_ERROR,
                exception.getReason()
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                0L,
                acceptanceAuditCount(offerId)
        );
    }

    // ==========================================
    // OFFER SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            BigDecimal principal,
            BigDecimal annualRate,
            Integer tenure,
            BigDecimal totalInterest,
            BigDecimal totalRepayment,
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private OfferSnapshot readSnapshot(
            UUID offerId) {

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

    private void assertContractPreserved(
            OfferSnapshot original,
            OfferSnapshot current) {

        assertEquals(
                original.principal(),
                current.principal()
        );

        assertEquals(
                original.annualRate(),
                current.annualRate()
        );

        assertEquals(
                original.tenure(),
                current.tenure()
        );

        assertEquals(
                original.totalInterest(),
                current.totalInterest()
        );

        assertEquals(
                original.totalRepayment(),
                current.totalRepayment()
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

    private long acceptanceAuditCount(
            UUID offerId) {

        Long count =
                jdbcTemplate.queryForObject(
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
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "acceptance-deadline-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash(
                "test-password-hash"
        );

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
                "Acceptance deadline verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(
                application
        );

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }
}
