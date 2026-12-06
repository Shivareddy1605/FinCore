
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.reset;

@SpringBootTest
class LoanOfferExpirationRollbackTests {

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

    @MockitoSpyBean
    private LoanOfferAuditRepository auditRepository;

    private UUID borrowerId;
    private UUID operationsId;
    private UUID adminId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String SIMULATED_FAILURE =
            "Simulated expiration audit insertion failure";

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

        borrowerId = createUser("BORROWER");

        operationsId = createUser("OPERATIONS");

        adminId = createUser("ADMIN");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: OPERATIONS EXPIRATION ROLLBACK
    // ==========================================

    @Test
    void operationsExpirationRollsBackWhenAuditFails() {

        UUID offerId = createOverdueOffer();

        verifyExpirationRollback(
                operationsId,
                offerId
        );
    }

    // ==========================================
    // TEST 2: ADMIN EXPIRATION ROLLBACK
    // ==========================================

    @Test
    void adminExpirationRollsBackWhenAuditFails() {

        UUID offerId = createOverdueOffer();

        verifyExpirationRollback(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 3: SUCCESSFUL EXPIRATION RETRY
    // ==========================================

    @Test
    void expirationCanBeRetriedAfterRollback() {

        UUID offerId = createOverdueOffer();

        verifyExpirationRollback(
                operationsId,
                offerId
        );

        reset(auditRepository);

        verifySuccessfulRetry(
                operationsId,
                offerId
        );
    }

    // ==========================================
    // TEST 4: FAILED EXPIRATION MUST NOT
    // RELEASE THE ACTIVE OFFER SLOT
    // ==========================================

    @Test
    void replacementCannotBeIssuedAfterFailedExpiration() {

        UUID originalOfferId =
                createOverdueOffer();

        verifyExpirationRollback(
                operationsId,
                originalOfferId
        );

        reset(auditRepository);

        OfferSnapshot original =
                readSnapshot(originalOfferId);

        UUID replacementId =
                createReplacementDraft();

        OfferSnapshot replacement =
                readSnapshot(replacementId);

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.issueOffer(
                                operationsId,
                                replacementId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Application already has an issued or accepted offer",
                exception.getReason()
        );

        assertEquals(
                original,
                readSnapshot(originalOfferId)
        );

        assertEquals(
                replacement,
                readSnapshot(replacementId)
        );

        assertEquals(
                "ISSUED",
                readStatus(originalOfferId)
        );

        assertEquals(
                "DRAFT",
                readStatus(replacementId)
        );

        assertEquals(
                0L,
                auditCount(
                        originalOfferId,
                        "EXPIRED"
                )
        );

        assertEquals(
                0L,
                auditCount(
                        replacementId,
                        "ISSUED"
                )
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 5: REPLACEMENT ISSUANCE AFTER
    // SUCCESSFUL EXPIRATION RETRY
    // ==========================================

    @Test
    void replacementCanBeIssuedAfterSuccessfulRetry() {

        UUID originalOfferId =
                createOverdueOffer();

        verifyExpirationRollback(
                operationsId,
                originalOfferId
        );

        reset(auditRepository);

        UUID replacementId =
                createReplacementDraft();

        verifySuccessfulRetry(
                adminId,
                originalOfferId
        );

        OfferSnapshot expiredSnapshot =
                readSnapshot(originalOfferId);

        LoanOffer replacement =
                offerService.issueOffer(
                        operationsId,
                        replacementId
                );

        assertEquals(
                replacementId,
                replacement.getId()
        );

        assertEquals(
                "ISSUED",
                replacement.getStatus()
        );

        assertEquals(
                Integer.valueOf(2),
                replacement.getVersion()
        );

        assertEquals(
                "ISSUED",
                readStatus(replacementId)
        );

        assertEquals(
                "EXPIRED",
                readStatus(originalOfferId)
        );

        assertEquals(
                expiredSnapshot,
                readSnapshot(originalOfferId)
        );

        assertNotNull(
                replacement.getIssuedAt()
        );

        assertNotNull(
                replacement.getExpiresAt()
        );

        assertTrue(
                replacement.getExpiresAt()
                        .isAfter(
                                replacement.getIssuedAt()
                        )
        );

        assertEquals(
                1L,
                auditCount(
                        originalOfferId,
                        "EXPIRED"
                )
        );

        assertEquals(
                adminId,
                auditActor(
                        originalOfferId,
                        "EXPIRED"
                )
        );

        assertEquals(
                1L,
                auditCount(
                        replacementId,
                        "ISSUED"
                )
        );

        assertEquals(
                operationsId,
                auditActor(
                        replacementId,
                        "ISSUED"
                )
        );

        assertEquals(
                TENURE,
                readSchedule(replacementId).size()
        );

        assertEquals(
                1L,
                activeOfferCount()
        );

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );
    }

    // ==========================================
    // COMPLETE ROLLBACK VERIFICATION
    // ==========================================

    private void verifyExpirationRollback(
            UUID actorId,
            UUID offerId) {

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalActiveOffers =
                activeOfferCount();

        assertEquals(
                "ISSUED",
                original.status()
        );

        assertEquals(
                TENURE,
                original.schedule().size()
        );

        assertEquals(
                1L,
                originalActiveOffers
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );

        assertFalse(
                databaseTime().isBefore(
                        readDeadline(offerId)
                )
        );

        // Simulate audit insertion failure only
        // after the status update reaches PostgreSQL.

        doAnswer(invocation -> {

            LoanOfferAudit audit =
                    invocation.getArgument(0);

            assertEquals(
                    offerId,
                    audit.getOfferId()
            );

            assertEquals(
                    actorId,
                    audit.getPerformedBy()
            );

            assertEquals(
                    "EXPIRED",
                    audit.getAction()
            );

            assertEquals(
                    "EXPIRED",
                    readStatus(offerId),
                    "Expiration must be persisted before audit insertion"
            );

            assertEquals(
                    original.contract(),
                    readContract(offerId)
            );

            assertEquals(
                    original.schedule(),
                    readSchedule(offerId)
            );

            assertEquals(
                    original.audits(),
                    readAudits(offerId)
            );

            assertEquals(
                    0L,
                    activeOfferCount()
            );

            throw new DataIntegrityViolationException(
                    SIMULATED_FAILURE
            );

        }).when(auditRepository).saveAndFlush(
                argThat(audit ->
                        audit != null
                                && offerId.equals(
                                        audit.getOfferId()
                                )
                                && "EXPIRED".equals(
                                        audit.getAction()
                                )
                )
        );

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> offerService.expireOffer(
                                actorId,
                                offerId
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains(SIMULATED_FAILURE)
        );

        verify(auditRepository, times(1))
                .saveAndFlush(
                        argThat(audit ->
                                audit != null
                                        && offerId.equals(
                                                audit.getOfferId()
                                        )
                                        && "EXPIRED".equals(
                                                audit.getAction()
                                        )
                        )
                );

        // No outer test transaction exists.
        // Inspect committed state after rollback.

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                original,
                current,
                "Failed expiration must preserve the original database state"
        );

        assertEquals(
                "ISSUED",
                current.status()
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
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
                originalActiveOffers,
                activeOfferCount()
        );

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );
    }

    // ==========================================
    // SUCCESSFUL RETRY VERIFICATION
    // ==========================================

    private void verifySuccessfulRetry(
            UUID actorId,
            UUID offerId) {

        OfferSnapshot original =
                readSnapshot(offerId);

        assertEquals(
                "ISSUED",
                original.status()
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );

        LoanOffer expired =
                offerService.expireOffer(
                        actorId,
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

        assertEquals(
                original.contract(),
                current.contract()
        );

        assertEquals(
                original.schedule(),
                current.schedule()
        );

        assertEquals(
                original.applicationStatus(),
                current.applicationStatus()
        );

        assertEquals(
                original.audits().size() + 1,
                current.audits().size()
        );

        assertTrue(
                current.audits()
                        .containsAll(original.audits())
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                actorId,
                auditActor(offerId, "EXPIRED")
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

        assertEquals(
                "APPROVED",
                readApplicationStatus()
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

        // Create the historical fixture before
        // assigning its immutable schedule.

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

        assertNotNull(
                readDeadline(offerId)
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

        assertEquals(
                1L,
                activeOfferCount()
        );

        return offerId;
    }

    // ==========================================
    // REPLACEMENT OFFER FIXTURE
    // ==========================================

    private UUID createReplacementDraft() {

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

        assertEquals(
                Integer.valueOf(2),
                draft.getVersion()
        );

        assertNull(
                draft.getIssuedAt()
        );

        assertNull(
                draft.getExpiresAt()
        );

        assertEquals(
                TENURE,
                readSchedule(draft.getId()).size()
        );

        return draft.getId();
    }

    // ==========================================
    // ACCOUNT FIXTURE
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "expiration-rollback-"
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
                "Expiration transaction rollback verification"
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

    // ==========================================
    // DATABASE VERIFICATION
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

    private UUID auditActor(
            UUID offerId,
            String action) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = ?
                """,
                UUID.class,
                offerId,
                action
        );
    }

    // ==========================================
    // DATABASE CLOCK AND DEADLINE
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
}
