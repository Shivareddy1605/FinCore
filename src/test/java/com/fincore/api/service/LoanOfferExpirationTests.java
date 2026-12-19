
package com.fincore.api.service;

import com.fincore.api.config.SystemActorIdentity;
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
class LoanOfferExpirationTests {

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

    private static final String INVALID_STATUS =
            "Only issued loan offers can be expired";

    private static final String DEADLINE_NOT_REACHED =
            "Loan offer expiration deadline has not been reached";

    @BeforeEach
    void setUp() {

        // Protect the main database.

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrowerId =
                createUser("BORROWER", "ACTIVE");

        operationsId =
                createUser("OPERATIONS", "ACTIVE");

        adminId =
                createUser("ADMIN", "ACTIVE");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: OPERATIONS EXPIRES OVERDUE OFFER
    // ==========================================

    @Test
    void operationsCanExpireOverdueOffer() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );
    }

    // ==========================================
    // TEST 2: ADMIN EXPIRES OVERDUE OFFER
    // ==========================================

    @Test
    void adminCanExpireOverdueOffer() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 3: PREMATURE EXPIRATION
    // ==========================================

    @Test
    void offerCannotExpireBeforeDeadline() {

        UUID offerId = createValidIssuedOffer();

        assertRejectedExpiration(
                operationsId,
                offerId,
                HttpStatus.CONFLICT,
                DEADLINE_NOT_REACHED
        );
    }

    // ==========================================
    // TEST 4: ADMIN CANNOT BYPASS DEADLINE
    // ==========================================

    @Test
    void adminCannotExpireOfferBeforeDeadline() {

        UUID offerId = createValidIssuedOffer();

        assertRejectedExpiration(
                adminId,
                offerId,
                HttpStatus.CONFLICT,
                DEADLINE_NOT_REACHED
        );
    }

    // ==========================================
    // TEST 5: BORROWER AUTHORIZATION
    // ==========================================

    @Test
    void borrowerCannotExpireOffer() {

        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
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
    void disabledOperationsCannotExpireOffer() {

        UUID disabledStaff =
                createUser("OPERATIONS", "DISABLED");

        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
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
    void disabledAdminCannotExpireOffer() {

        UUID disabledAdmin =
                createUser("ADMIN", "DISABLED");

        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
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
    void unknownStaffCannotExpireOffer() {

        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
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

        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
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
                        () -> offerService.expireOffer(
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
    // TEST 11: UNKNOWN OFFER
    // ==========================================

    @Test
    void unknownOfferIsRejected() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.expireOffer(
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
    // TEST 12: DRAFT CANNOT EXPIRE
    // ==========================================

    @Test
    void draftOfferCannotExpire() {

        UUID offerId = createDraft();

        assertRejectedExpiration(
                operationsId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_STATUS
        );
    }

    // ==========================================
    // TEST 13: ACCEPTED OFFER CANNOT EXPIRE
    // ==========================================

    @Test
    void acceptedOfferCannotExpire() {

        UUID offerId = createValidIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertRejectedExpiration(
                operationsId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_STATUS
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
    // TEST 14: WITHDRAWN OFFER CANNOT EXPIRE
    // ==========================================

    @Test
    void withdrawnOfferCannotExpire() {

        UUID offerId = createOverdueOffer();

        offerService.withdrawOffer(
                operationsId,
                offerId
        );

        assertRejectedExpiration(
                adminId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_STATUS
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );
    }

    // ==========================================
    // TEST 15: REPEATED EXPIRATION
    // ==========================================

    @Test
    void expiredOfferCannotExpireAgain() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        assertRejectedExpiration(
                adminId,
                offerId,
                HttpStatus.CONFLICT,
                INVALID_STATUS
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                operationsId,
                expirationAuditActor(offerId)
        );
    }

    // ==========================================
    // TEST 16: EXPIRED OFFER CANNOT BE ACCEPTED
    // ==========================================

    @Test
    void expiredOfferCannotBeAccepted() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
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
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // TEST 17: EXPIRED OFFER CANNOT BE WITHDRAWN
    // ==========================================

    @Test
    void expiredOfferCannotBeWithdrawn() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.withdrawOffer(
                                adminId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Only draft or issued loan offers can be withdrawn",
                exception.getReason()
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // TEST 18: EXPIRED OFFER CANNOT BE REISSUED
    // ==========================================

    @Test
    void expiredOfferCannotBeReissued() {

        UUID offerId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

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
                "Only draft loan offers can be issued",
                exception.getReason()
        );

        assertEquals(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // TEST 19: REPLACEMENT OFFER AFTER EXPIRATION
    // ==========================================

    @Test
    void replacementOfferCanBeIssuedAfterExpiration() {

        UUID firstOfferId = createOverdueOffer();

        assertSuccessfulExpiration(
                operationsId,
                firstOfferId
        );

        OfferSnapshot originalExpiredOffer =
                readSnapshot(firstOfferId);

        UUID replacementId =
                createValidIssuedOffer();

        assertNotEquals(
                firstOfferId,
                replacementId
        );

        assertEquals(
                "EXPIRED",
                readStatus(firstOfferId)
        );

        assertEquals(
                "ISSUED",
                readStatus(replacementId)
        );

        Integer version =
                jdbcTemplate.queryForObject(
                        """
                        SELECT version
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        Integer.class,
                        replacementId
                );

        assertEquals(
                Integer.valueOf(2),
                version
        );

        assertEquals(
                originalExpiredOffer,
                readSnapshot(firstOfferId)
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 20: EXPIRATION PRESERVES APPLICATION
    // ==========================================

    @Test
    void expirationDoesNotChangeApplicationStatus() {

        UUID offerId = createOverdueOffer();

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );

        assertSuccessfulExpiration(
                adminId,
                offerId
        );

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );
    }

    // ==========================================
    // SUCCESSFUL EXPIRATION VERIFICATION
    // ==========================================

    private void assertSuccessfulExpiration(
            UUID staffId,
            UUID offerId) {

        OfferSnapshot original =
                readSnapshot(offerId);

        assertEquals(
                "ISSUED",
                original.status()
        );

        assertEquals(
                TENURE,
                original.schedule().size()
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );

        OffsetDateTime deadline =
                readDeadline(offerId);

        assertNotNull(deadline);

        assertFalse(
                databaseTime().isBefore(deadline)
        );

        LoanOffer expired =
                offerService.expireOffer(
                        staffId,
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

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                "EXPIRED",
                current.status()
        );

        // Preserve all contractual fields,
        // including both validity timestamps.

        assertEquals(
                original.contract(),
                current.contract()
        );

        // Verify every repayment installment.

        assertEquals(
                original.schedule(),
                current.schedule()
        );

        // Preserve all earlier audit records.

        assertEquals(
                original.audits().size() + 1,
                current.audits().size()
        );

        assertTrue(
                current.audits()
                        .containsAll(original.audits())
        );

        assertEquals(
                original.applicationStatus(),
                current.applicationStatus()
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                staffId,
                expirationAuditActor(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                0L,
                activeOfferCount()
        );
    }

    // ==========================================
    // REJECTED EXPIRATION VERIFICATION
    // ==========================================

    private void assertRejectedExpiration(
            UUID staffId,
            UUID offerId,
            HttpStatus expectedStatus,
            String expectedReason) {

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalActiveOffers =
                activeOfferCount();

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.expireOffer(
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

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                originalActiveOffers,
                activeOfferCount()
        );
    }

    // ==========================================
    // OVERDUE OFFER FIXTURE
    // ==========================================

    private UUID createOverdueOffer() {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime now =
                databaseTime();

        OffsetDateTime createdAt =
                now.minusDays(10);

        OffsetDateTime issuedAt =
                now.minusDays(9);

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        // Assign creation time before generating
        // the immutable repayment schedule.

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

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertFalse(
                databaseTime().isBefore(
                        readDeadline(offerId)
                )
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

        return offerId;
    }

    // ==========================================
    // STANDARD OFFER FIXTURES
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
                readStatus(draft.getId())
        );

        return draft.getId();
    }

    private UUID createValidIssuedOffer() {

        UUID offerId = createDraft();

        LoanOffer issued =
                offerService.issueOffer(
                        operationsId,
                        offerId
                );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertNotNull(issued.getExpiresAt());

        assertTrue(
                databaseTime().isBefore(
                        readDeadline(offerId)
                )
        );

        return offerId;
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
                "expiration-test-"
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
                "Loan offer expiration verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // COMPLETE DATABASE SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            Map<String, Object> contract,
            List<Map<String, Object>> schedule,
            List<Map<String, Object>> audits,
            String applicationStatus) {
    }

    private OfferSnapshot readSnapshot(UUID offerId) {

        return new OfferSnapshot(
                readStatus(offerId),
                readContract(offerId),
                readSchedule(offerId),
                readAudits(offerId),
                readApplicationStatus()
        );
    }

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
                SELECT *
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
                SELECT *
                FROM loan_offer_audit
                WHERE offer_id = ?
                ORDER BY performed_at, id
                """,
                offerId
        );
    }

    // ==========================================
    // AUDIT HELPERS
    // ==========================================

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

    private UUID expirationAuditActor(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'EXPIRED'
                """,
                UUID.class,
                offerId
        );
    }

    // ==========================================
    // DATABASE DEADLINE AND CLOCK
    // ==========================================

    private OffsetDateTime readDeadline(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> rs.getObject(
                        "expires_at",
                        OffsetDateTime.class
                ),
                offerId
        );
    }

    private OffsetDateTime databaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) -> rs.getObject(
                        1,
                        OffsetDateTime.class
                )
        );
    }

    // ==========================================
    // APPLICATION STATE VERIFICATION
    // ==========================================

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

    @Test
    void automaticExpirationRecordsSystemActor() {
        UUID offerId = createOverdueOffer();
        OfferSnapshot original = readSnapshot(offerId);

        LoanOffer expired = offerService.expireAutomatically(offerId);

        assertEquals("EXPIRED", expired.getStatus());
        assertEquals(original.contract(), readSnapshot(offerId).contract());
        assertEquals(original.schedule(), readSnapshot(offerId).schedule());
        assertEquals(1L, auditCount(offerId, "EXPIRED"));
        assertEquals(SystemActorIdentity.ID, expirationAuditActor(offerId));
    }

    @Test
    void automaticExpirationCannotExpireFutureOffer() {
        UUID offerId = createValidIssuedOffer();

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> offerService.expireAutomatically(offerId));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("ISSUED", readStatus(offerId));
        assertEquals(0L, auditCount(offerId, "EXPIRED"));
    }

    @Test
    void systemActorCannotUseManualExpiration() {
        UUID offerId = createOverdueOffer();

        assertRejectedExpiration(
                SystemActorIdentity.ID,
                offerId,
                HttpStatus.FORBIDDEN,
                "Active operations or admin account required");
    }
}
