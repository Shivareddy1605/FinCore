
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.reset;

@SpringBootTest
class LoanOfferAcceptanceRollbackTests {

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

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    @Test
    void acceptanceMustRollbackWhenAuditInsertionFails() {

        // 1. Protect the main database.

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        // 2. Create committed test fixtures.

        UUID borrowerId = createUser("BORROWER");

        UUID staffId = createUser("OPERATIONS");

        UUID applicationId =
                createApprovedApplication(borrowerId);

        // 3. Create and issue a valid loan offer.

        LoanOffer draft = offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );

        LoanOffer issued = offerService.issueOffer(
                staffId,
                draft.getId()
        );

        UUID offerId = issued.getId();

        // 4. Verify the committed initial state.

        assertEquals(
                "ISSUED",
                getPersistedStatus(offerId)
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
                auditCount(offerId, "ACCEPTED")
        );

        assertFinancialIntegrity(offerId);

        // 5. Simulate acceptance audit failure.
        //
        // Verify that the ACCEPTED status has already
        // been written inside the transaction.

        doAnswer(invocation -> {

            LoanOfferAudit audit =
                    invocation.getArgument(0);

            assertEquals(
                    offerId,
                    audit.getOfferId()
            );

            assertEquals(
                    borrowerId,
                    audit.getPerformedBy()
            );

            assertEquals(
                    "ACCEPTED",
                    audit.getAction()
            );

            assertEquals(
                    "ACCEPTED",
                    getPersistedStatus(offerId),
                    "Status must be written before audit insertion"
            );

            System.out.println(
                    "Status before simulated audit failure: ACCEPTED"
            );

            throw new DataIntegrityViolationException(
                    "Simulated acceptance audit insertion failure"
            );

        }).when(auditRepository).saveAndFlush(
                argThat(audit ->
                        audit != null
                                && offerId.equals(
                                        audit.getOfferId())
                                && "ACCEPTED".equals(
                                        audit.getAction())
                )
        );

        // 6. Execute the actual acceptance transaction.

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> offerService.acceptOffer(
                                borrowerId,
                                offerId
                        )
                );

        assertTrue(
                exception.getMessage().contains(
                        "Simulated acceptance audit insertion failure"
                )
        );

        verify(auditRepository, times(1))
                .saveAndFlush(
                        argThat(audit ->
                                audit != null
                                        && offerId.equals(
                                                audit.getOfferId())
                                        && "ACCEPTED".equals(
                                                audit.getAction())
                        )
                );

        // 7. Independently inspect committed database state.

        assertEquals(
                "ISSUED",
                getPersistedStatus(offerId),
                "Acceptance status must rollback"
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED"),
                "Failed acceptance must not leave an audit"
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
                staffId,
                getAuditActor(offerId, "ISSUED")
        );

        assertApplicationApproved(applicationId);

        assertSingleActiveOffer(applicationId);

        assertFinancialIntegrity(offerId);

        System.out.println();

        System.out.println(
                "=== ACCEPTANCE ROLLBACK VERIFIED ==="
        );

        System.out.println(
                "Status before failure: ACCEPTED"
        );

        System.out.println(
                "Committed status after rollback: ISSUED"
        );

        System.out.println(
                "Committed ACCEPTED audit events: 0"
        );

        System.out.println(
                "Original DRAFT_CREATED audit events: 1"
        );

        System.out.println(
                "Original ISSUED audit events: 1"
        );

        System.out.println(
                "Repayment installments preserved: 12"
        );

        System.out.println(
                "Financial terms: VERIFIED"
        );

        // 8. Remove the simulated failure.
        //
        // Prove the borrower can retry successfully.

        reset(auditRepository);

        LoanOffer accepted = offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertEquals(
                "ACCEPTED",
                accepted.getStatus()
        );

        assertEquals(
                "ACCEPTED",
                getPersistedStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                borrowerId,
                getAuditActor(offerId, "ACCEPTED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertApplicationApproved(applicationId);

        assertSingleActiveOffer(applicationId);

        assertFinancialIntegrity(offerId);

        System.out.println(
                "Retry after rollback: SUCCESS"
        );

        System.out.println(
                "Final committed status: ACCEPTED"
        );

        System.out.println(
                "Final ACCEPTED audit events: 1"
        );

        System.out.println(
                "===================================="
        );

        /*
         * Committed test fixtures are retained because
         * audit and repayment records are immutable.
         *
         * TODO: Disposable test database isolation.
         */
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "acceptance-rollback-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

        userRepository.saveAndFlush(user);

        return id;
    }

    private UUID createApprovedApplication(
            UUID borrowerId) {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Acceptance transaction rollback verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // DATABASE VERIFICATION
    // ==========================================

    private String getPersistedStatus(UUID offerId) {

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

    private long auditCount(
            UUID offerId,
            String action) {

        Long count = jdbcTemplate.queryForObject(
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

    private UUID getAuditActor(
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

    private void assertApplicationApproved(
            UUID applicationId) {

        String status = jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_applications
                WHERE id = ?
                """,
                String.class,
                applicationId
        );

        assertEquals("APPROVED", status);
    }

    private void assertSingleActiveOffer(
            UUID applicationId) {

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

        assertEquals(1L, count.longValue());
    }

    private void assertFinancialIntegrity(
            UUID offerId) {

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
