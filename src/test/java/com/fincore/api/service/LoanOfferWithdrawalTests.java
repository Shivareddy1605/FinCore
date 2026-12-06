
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferWithdrawalTests {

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
    private UUID operationsId;
    private UUID adminId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String INVALID_WITHDRAWAL =
            "Only draft or issued loan offers can be withdrawn";

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrowerId = createUser("BORROWER", "ACTIVE");

        operationsId = createUser("OPERATIONS", "ACTIVE");

        adminId = createUser("ADMIN", "ACTIVE");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: WITHDRAW DRAFT OFFER
    // ==========================================

    @Test
    void operationsCanWithdrawDraftOffer() {

        UUID offerId = createDraft();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );

        assertNull(
                readContract(offerId).get("issued_at")
        );

        assertNull(
                readContract(offerId).get("expires_at")
        );
    }

    // ==========================================
    // TEST 2: WITHDRAW ISSUED OFFER
    // ==========================================

    @Test
    void operationsCanWithdrawIssuedOffer() {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 3: ADMIN AUTHORIZATION
    // ==========================================

    @Test
    void adminCanWithdrawDraftOffer() {

        UUID offerId = createDraft();

        assertSuccessfulWithdrawal(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 4: ADMIN WITHDRAWS ISSUED OFFER
    // ==========================================

    @Test
    void adminCanWithdrawIssuedOffer() {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 5: BORROWER CANNOT WITHDRAW
    // ==========================================

    @Test
    void borrowerCannotWithdrawOffer() {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                borrowerId,
                offerId,
                HttpStatus.FORBIDDEN,
                "Active operations or admin account required"
        );
    }

    // ==========================================
    // TEST 6: DISABLED OPERATIONS ACCOUNT
    // ==========================================

    @Test
    void disabledOperationsCannotWithdrawOffer() {

        UUID disabledStaff =
                createUser("OPERATIONS", "DISABLED");

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                disabledStaff,
                offerId,
                HttpStatus.FORBIDDEN,
                "Active operations or admin account required"
        );
    }

    // ==========================================
    // TEST 7: DISABLED ADMIN ACCOUNT
    // ==========================================

    @Test
    void disabledAdminCannotWithdrawOffer() {

        UUID disabledAdmin =
                createUser("ADMIN", "DISABLED");

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                disabledAdmin,
                offerId,
                HttpStatus.FORBIDDEN,
                "Active operations or admin account required"
        );
    }

    // ==========================================
    // TEST 8: UNKNOWN STAFF ACCOUNT
    // ==========================================

    @Test
    void unknownStaffCannotWithdrawOffer() {

        UUID offerId = createDraft();

        assertRejectedWithdrawal(
                UUID.randomUUID(),
                offerId,
                HttpStatus.FORBIDDEN,
                "Staff account not available"
        );
    }

    // ==========================================
    // TEST 9: NULL STAFF ID
    // ==========================================

    @Test
    void missingStaffIdIsRejected() {

        UUID offerId = createDraft();

        assertRejectedWithdrawal(
                null,
                offerId,
                HttpStatus.FORBIDDEN,
                "Staff account is required"
        );
    }

    // ==========================================
    // TEST 10: NULL OFFER ID
    // ==========================================

    @Test
    void missingOfferIdIsRejected() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.withdrawOffer(
                                operationsId,
                                null
                        )
                );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );

        assertEquals(
                "Offer ID is required",
                exception.getReason()
        );
    }

    // ==========================================
    // TEST 11: NONEXISTENT OFFER
    // ==========================================

    @Test
    void unknownOfferIsRejected() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.withdrawOffer(
                                operationsId,
                                UUID.randomUUID()
                        )
                );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        assertEquals(
                "Loan offer not found",
                exception.getReason()
        );
    }

    // ==========================================
    // TEST 12: ACCEPTED OFFER IS TERMINAL
    // ==========================================

    @Test
    void acceptedOfferCannotBeWithdrawn() {

        UUID offerId = createIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertRejectedWithdrawal(
                operationsId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_WITHDRAWAL
        );

        assertEquals(
                "ACCEPTED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );
    }

    // ==========================================
    // TEST 13: EXPIRED OFFER IS TERMINAL
    // V23-COMPATIBLE FIXTURE
    // ==========================================

    @Test
    void expiredOfferCannotBeWithdrawn() {

        // Create an offer whose contractual
        // expiration deadline has already passed.

        UUID offerId = createOverdueIssuedOffer();

        LoanOffer expired =
                offerService.expireOffer(
                        operationsId,
                        offerId
                );

        assertEquals(
                offerId,
                expired.getId()
        );

        assertEquals(
                "EXPIRED",
                expired.getStatus()
        );

        assertEquals(
                "EXPIRED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertRejectedWithdrawal(
                operationsId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_WITHDRAWAL
        );

        assertEquals(
                "EXPIRED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(0L, activeOfferCount());
    }

    // ==========================================
    // TEST 14: REPEATED WITHDRAWAL
    // ==========================================

    @Test
    void withdrawnOfferCannotBeWithdrawnAgain() {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertRejectedWithdrawal(
                adminId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_WITHDRAWAL
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                operationsId,
                withdrawalAuditActor(offerId)
        );
    }

    // ==========================================
    // TEST 15: WITHDRAWN OFFER CANNOT BE ACCEPTED
    // ==========================================

    @Test
    void borrowerCannotAcceptWithdrawnOffer() {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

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
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );
    }

    // ==========================================
    // TEST 16: WITHDRAWN DRAFT CANNOT BE ISSUED
    // ==========================================

    @Test
    void withdrawnDraftCannotBeIssued() {

        UUID offerId = createDraft();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.issueOffer(
                                operationsId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 17: NEW OFFER VERSION AFTER WITHDRAWAL
    // ==========================================

    @Test
    void newOfferCanBeIssuedAfterWithdrawal() {

        UUID firstOfferId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                firstOfferId
        );

        UUID secondOfferId = createIssuedOffer();

        assertNotEquals(
                firstOfferId,
                secondOfferId
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(firstOfferId)
        );

        assertEquals(
                "ISSUED",
                readStatus(secondOfferId)
        );

        Integer secondVersion =
                jdbcTemplate.queryForObject(
                        """
                        SELECT version
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        Integer.class,
                        secondOfferId
                );

        assertEquals(
                Integer.valueOf(2),
                secondVersion
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // SUCCESSFUL WITHDRAWAL VERIFICATION
    // ==========================================

    private void assertSuccessfulWithdrawal(
            UUID staffId,
            UUID offerId) {

        Map<String, Object> originalContract =
                readContract(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        String originalApplicationStatus =
                readApplicationStatus();

        assertEquals(
                TENURE,
                originalSchedule.size()
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        LoanOffer withdrawn =
                offerService.withdrawOffer(
                        staffId,
                        offerId
                );

        assertEquals(
                offerId,
                withdrawn.getId()
        );

        assertEquals(
                "WITHDRAWN",
                withdrawn.getStatus()
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                originalContract,
                readContract(offerId)
        );

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                staffId,
                withdrawalAuditActor(offerId)
        );

        List<Map<String, Object>> currentAudits =
                readAudits(offerId);

        assertEquals(
                originalAudits.size() + 1,
                currentAudits.size()
        );

        assertTrue(
                currentAudits.containsAll(
                        originalAudits
                )
        );

        assertEquals(
                originalApplicationStatus,
                readApplicationStatus()
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );
    }

    // ==========================================
    // REJECTED WITHDRAWAL VERIFICATION
    // ==========================================

    private void assertRejectedWithdrawal(
            UUID staffId,
            UUID offerId,
            HttpStatus expectedStatus,
            String expectedReason) {

        String originalStatus =
                readStatus(offerId);

        Map<String, Object> originalContract =
                readContract(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        String originalApplicationStatus =
                readApplicationStatus();

        long originalActiveOffers =
                activeOfferCount();

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.withdrawOffer(
                                staffId,
                                offerId
                        )
                );

        assertEquals(
                expectedStatus,
                exception.getStatusCode()
        );

        assertEquals(
                expectedReason,
                exception.getReason()
        );

        // No persisted data may change after rejection.

        assertEquals(
                originalStatus,
                readStatus(offerId)
        );

        assertEquals(
                originalContract,
                readContract(offerId)
        );

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                originalAudits,
                readAudits(offerId)
        );

        assertEquals(
                originalApplicationStatus,
                readApplicationStatus()
        );

        assertEquals(
                originalActiveOffers,
                activeOfferCount()
        );
    }

    // ==========================================
    // OVERDUE OFFER FIXTURE
    // ==========================================

    private UUID createOverdueIssuedOffer() {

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

        // Establish creation time before
        // generating the immutable schedule.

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
                        applicationId,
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

        insertAudit(
                offerId,
                operationsId,
                "DRAFT_CREATED",
                createdAt
        );

        // Assign contractual timestamps during
        // issuance without modifying them later.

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

        insertAudit(
                offerId,
                operationsId,
                "ISSUED",
                issuedAt
        );

        OffsetDateTime persistedDeadline =
                jdbcTemplate.queryForObject(
                        """
                        SELECT expires_at
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        (rs, rowNum) ->
                                rs.getObject(
                                        "expires_at",
                                        OffsetDateTime.class
                                ),
                        offerId
                );

        assertNotNull(persistedDeadline);

        assertFalse(
                databaseTime().isBefore(
                        persistedDeadline
                ),
                "Expiration fixture must be overdue"
        );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertEquals(
                TENURE,
                readSchedule(offerId).size()
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(1L, activeOfferCount());

        return offerId;
    }

    private void insertAudit(
            UUID offerId,
            UUID actorId,
            String action,
            OffsetDateTime performedAt) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO loan_offer_audit (
                            id,
                            offer_id,
                            performed_by,
                            action,
                            performed_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        UUID.randomUUID(),
                        offerId,
                        actorId,
                        action,
                        performedAt
                )
        );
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
    // OFFER FIXTURES
    // ==========================================

    private UUID createDraft() {

        LoanOffer draft =
                offerService.createDraft(
                        operationsId,
                        applicationId,
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        assertEquals(
                "DRAFT",
                draft.getStatus()
        );

        return draft.getId();
    }

    private UUID createIssuedOffer() {

        UUID offerId = createDraft();

        LoanOffer issued =
                offerService.issueOffer(
                        operationsId,
                        offerId
                );

        assertEquals(
                "ISSUED",
                issued.getStatus()
        );

        assertNotNull(issued.getIssuedAt());

        assertNotNull(issued.getExpiresAt());

        return issued.getId();
    }

    // ==========================================
    // ACCOUNT FIXTURE
    // ==========================================

    private UUID createUser(
            String role,
            String status) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "withdrawal-test-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash(
                "test-password-hash"
        );

        user.setRole(role);

        user.setStatus(status);

        userRepository.saveAndFlush(user);

        return id;
    }

    // ==========================================
    // APPLICATION FIXTURE
    // ==========================================

    private UUID createApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Loan offer withdrawal verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // DATABASE STATE VERIFICATION
    // ==========================================

    private String readStatus(UUID offerId) {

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

    private Map<String, Object> readContract(
            UUID offerId) {

        return jdbcTemplate.queryForMap(
                """
                SELECT
                    id,
                    application_id,
                    version,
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
                offerId
        );
    }

    private List<Map<String, Object>> readSchedule(
            UUID offerId) {

        return jdbcTemplate.queryForList(
                """
                SELECT
                    id,
                    offer_id,
                    installment_number,
                    opening_balance,
                    installment_amount,
                    principal_amount,
                    interest_amount,
                    closing_balance,
                    created_at
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                ORDER BY installment_number
                """,
                offerId
        );
    }

    private List<Map<String, Object>> readAudits(
            UUID offerId) {

        return jdbcTemplate.queryForList(
                """
                SELECT
                    id,
                    offer_id,
                    performed_by,
                    action,
                    performed_at
                FROM loan_offer_audit
                WHERE offer_id = ?
                ORDER BY performed_at, id
                """,
                offerId
        );
    }

    private long auditCount(
            UUID offerId,
            String action) {

        Long count =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND action = ?
                        """,
                        Long.class,
                        offerId,
                        action
                );

        assertNotNull(count);

        return count;
    }

    private UUID withdrawalAuditActor(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'WITHDRAWN'
                """,
                UUID.class,
                offerId
        );
    }

    private String readApplicationStatus() {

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

    private long activeOfferCount() {

        Long count =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offers
                        WHERE application_id = ?
                          AND status IN (
                              'ISSUED',
                              'ACCEPTED'
                          )
                        """,
                        Long.class,
                        applicationId
                );

        assertNotNull(count);

        return count;
    }
}
