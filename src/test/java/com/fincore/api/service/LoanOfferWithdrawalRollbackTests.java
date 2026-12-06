
package com.fincore.api.service;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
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
class LoanOfferWithdrawalRollbackTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private LoanOfferAuditRepository auditRepository;

    private UUID borrowerId;
    private UUID staffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String SIMULATED_FAILURE =
            "Simulated withdrawal audit insertion failure";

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

        staffId = createUser("OPERATIONS");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: DRAFT WITHDRAWAL ROLLBACK
    // ==========================================

    @Test
    void draftWithdrawalRollsBackWhenAuditFails() {

        UUID offerId = createDraft();

        verifyWithdrawalRollback(
                offerId,
                "DRAFT"
        );
    }

    // ==========================================
    // TEST 2: ISSUED WITHDRAWAL ROLLBACK
    // ==========================================

    @Test
    void issuedWithdrawalRollsBackWhenAuditFails() {

        UUID offerId = createIssuedOffer();

        verifyWithdrawalRollback(
                offerId,
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 3: RETRY AFTER DRAFT ROLLBACK
    // ==========================================

    @Test
    void draftWithdrawalCanBeRetriedAfterRollback() {

        UUID offerId = createDraft();

        verifyWithdrawalRollback(
                offerId,
                "DRAFT"
        );

        reset(auditRepository);

        verifySuccessfulRetry(offerId);
    }

    // ==========================================
    // TEST 4: RETRY AFTER ISSUED ROLLBACK
    // ==========================================

    @Test
    void issuedWithdrawalCanBeRetriedAfterRollback() {

        UUID offerId = createIssuedOffer();

        verifyWithdrawalRollback(
                offerId,
                "ISSUED"
        );

        reset(auditRepository);

        verifySuccessfulRetry(offerId);
    }

    // ==========================================
    // TEST 5: BORROWER CAN ACCEPT AFTER
    // FAILED WITHDRAWAL
    // ==========================================

    @Test
    void failedWithdrawalDoesNotPreventAcceptance() {

        UUID offerId = createIssuedOffer();

        verifyWithdrawalRollback(
                offerId,
                "ISSUED"
        );

        reset(auditRepository);

        Map<String, Object> originalContract =
                readContract(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        LoanOffer accepted =
                offerService.acceptOffer(
                        borrowerId,
                        offerId
                );

        assertEquals(
                "ACCEPTED",
                accepted.getStatus()
        );

        assertEquals(
                "ACCEPTED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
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

    private void verifyWithdrawalRollback(
            UUID offerId,
            String expectedOriginalStatus) {

        assertEquals(
                expectedOriginalStatus,
                readStatus(offerId)
        );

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

        assertEquals(
                TENURE,
                originalSchedule.size()
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        // Fail audit insertion after the status
        // update has been flushed to PostgreSQL.

        doAnswer(invocation -> {

            LoanOfferAudit audit =
                    invocation.getArgument(0);

            assertEquals(
                    offerId,
                    audit.getOfferId()
            );

            assertEquals(
                    staffId,
                    audit.getPerformedBy()
            );

            assertEquals(
                    "WITHDRAWN",
                    audit.getAction()
            );

            assertEquals(
                    "WITHDRAWN",
                    readStatus(offerId),
                    "Withdrawal must be persisted before audit insertion"
            );

            assertEquals(
                    originalContract,
                    readContract(offerId)
            );

            assertEquals(
                    originalSchedule,
                    readSchedule(offerId)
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
                                && "WITHDRAWN".equals(
                                        audit.getAction()
                                )
                )
        );

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> offerService.withdrawOffer(
                                staffId,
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
                                        && "WITHDRAWN".equals(
                                                audit.getAction()
                                        )
                        )
                );

        // No outer test transaction exists.
        // Read committed state after rollback.

        assertEquals(
                expectedOriginalStatus,
                readStatus(offerId),
                "Original status must be restored"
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
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                originalApplicationStatus,
                readApplicationStatus()
        );

        assertEquals(
                originalActiveOffers,
                activeOfferCount()
        );

        System.out.println(
                "Withdrawal rollback verified: "
                        + expectedOriginalStatus
        );
    }

    // ==========================================
    // SUCCESSFUL RETRY VERIFICATION
    // ==========================================

    private void verifySuccessfulRetry(
            UUID offerId) {

        Map<String, Object> originalContract =
                readContract(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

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
                0L,
                activeOfferCount()
        );

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );

        System.out.println(
                "Withdrawal retry after rollback: SUCCESS"
        );
    }

    // ==========================================
    // OFFER FIXTURES
    // ==========================================

    private UUID createDraft() {

        LoanOffer draft =
                offerService.createDraft(
                        staffId,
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

    private UUID createIssuedOffer() {

        UUID offerId = createDraft();

        LoanOffer issued =
                offerService.issueOffer(
                        staffId,
                        offerId
                );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertNotNull(issued.getIssuedAt());

        assertNotNull(issued.getExpiresAt());

        return offerId;
    }

    // ==========================================
    // ACCOUNT FIXTURE
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "withdrawal-rollback-"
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
                "Withdrawal transaction rollback verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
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
