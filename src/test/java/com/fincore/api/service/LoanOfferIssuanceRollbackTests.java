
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
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.reset;

@SpringBootTest
class LoanOfferIssuanceRollbackTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanOfferValidityPolicy validityPolicy;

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
    void issuanceMustRollbackWhenAuditInsertionFails() {

        // 1. Protect the main database.

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        // 2. Create committed test fixtures.

        UUID borrowerId =
                createUser("BORROWER");

        UUID staffId =
                createUser("OPERATIONS");

        UUID applicationId =
                createApprovedApplication(borrowerId);

        // 3. Create and commit a valid draft.

        LoanOffer draft =
                offerService.createDraft(
                        staffId,
                        applicationId,
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        UUID offerId = draft.getId();

        assertNoValidityTimestamps(offerId);

        assertEquals(
                "DRAFT",
                getPersistedStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );

        assertFinancialIntegrity(offerId);

        // 4. Simulate issuance audit insertion failure.
        //
        // First verify that the offer status and validity
        // timestamps have already been written inside
        // the service transaction.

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
                    "ISSUED",
                    audit.getAction()
            );

            assertEquals(
                    "ISSUED",
                    getPersistedStatus(offerId),
                    "Status must be written before audit insertion"
            );

            assertPersistedValidity(offerId);

            System.out.println(
                    "Status before simulated audit failure: ISSUED"
            );

            System.out.println(
                    "Validity timestamps before failure: PRESENT"
            );

            throw new DataIntegrityViolationException(
                    "Simulated issuance audit insertion failure"
            );

        }).when(auditRepository).saveAndFlush(
                argThat(audit ->
                        audit != null
                                && offerId.equals(
                                        audit.getOfferId())
                                && "ISSUED".equals(
                                        audit.getAction())
                )
        );

        // 5. Execute the actual transactional service.

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> offerService.issueOffer(
                                staffId,
                                offerId
                        )
                );

        assertTrue(
                exception.getMessage().contains(
                        "Simulated issuance audit insertion failure"
                )
        );

        // 6. Verify that the audit insertion was attempted.

        verify(auditRepository, times(1))
                .saveAndFlush(
                        argThat(audit ->
                                audit != null
                                        && offerId.equals(
                                                audit.getOfferId())
                                        && "ISSUED".equals(
                                                audit.getAction())
                        )
                );

        // 7. Independently inspect the committed database.

        assertEquals(
                "DRAFT",
                getPersistedStatus(offerId),
                "Issuance status must rollback"
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED"),
                "Failed issuance must not leave an audit event"
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED"),
                "Original creation audit must remain intact"
        );

        assertNoValidityTimestamps(offerId);

        // 8. Verify original application status.

        String applicationStatus =
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_applications
                        WHERE id = ?
                        """,
                        String.class,
                        applicationId
                );

        assertEquals(
                "APPROVED",
                applicationStatus
        );

        // 9. Verify original financial terms and schedule.

        assertFinancialIntegrity(offerId);

        // 10. Report the verified rollback behaviour.

        System.out.println();

        System.out.println(
                "=== ISSUANCE ROLLBACK VERIFICATION ==="
        );

        System.out.println(
                "Status before audit failure: ISSUED"
        );

        System.out.println(
                "Committed status after rollback: "
                        + getPersistedStatus(offerId)
        );

        System.out.println(
                "Committed issued_at after rollback: NULL"
        );

        System.out.println(
                "Committed expires_at after rollback: NULL"
        );

        System.out.println(
                "Committed ISSUED audit events: "
                        + auditCount(offerId, "ISSUED")
        );

        System.out.println(
                "Original DRAFT_CREATED audit events: "
                        + auditCount(
                                offerId,
                                "DRAFT_CREATED"
                        )
        );

        System.out.println(
                "Original repayment installments: 12"
        );

        System.out.println(
                "Original financial terms: VERIFIED"
        );

        System.out.println(
                "Application status: APPROVED"
        );

        System.out.println(
                "======================================"
        );

        // 11. Remove the simulated failure and retry issuance.

        reset(auditRepository);

        LoanOffer retried =
                offerService.issueOffer(
                        staffId,
                        offerId
                );

        assertEquals(
                "ISSUED",
                retried.getStatus()
        );

        assertEquals(
                "ISSUED",
                getPersistedStatus(offerId)
        );

        assertPersistedValidity(offerId);

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertFinancialIntegrity(offerId);

        System.out.println();

        System.out.println(
                "=== ISSUANCE RETRY VERIFICATION ==="
        );

        System.out.println(
                "Retry status: ISSUED"
        );

        System.out.println(
                "Issuance timestamp: PERSISTED"
        );

        System.out.println(
                "Expiration timestamp: PERSISTED"
        );

        System.out.println(
                "Configured validity duration: VERIFIED"
        );

        System.out.println(
                "ISSUED audit events: 1"
        );

        System.out.println(
                "Financial integrity: VERIFIED"
        );

        System.out.println(
                "Validity timestamps rolled back and retry succeeded"
        );

        System.out.println(
                "=================================="
        );

        /*
         * Committed fixture records are intentionally
         * retained because V11 and V13 prohibit deleting
         * immutable audit and repayment schedule records.
         *
         * TODO: Disposable test database isolation.
         */
    }

    // ==========================================
    // VALIDITY TIMESTAMP VERIFICATION
    // ==========================================

    private record ValidityTimestamps(
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private ValidityTimestamps readValidity(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT issued_at, expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new ValidityTimestamps(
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

        ValidityTimestamps validity =
                readValidity(offerId);

        assertNotNull(validity);

        assertNull(
                validity.issuedAt(),
                "Issuance timestamp must be NULL"
        );

        assertNull(
                validity.expiresAt(),
                "Expiration timestamp must be NULL"
        );
    }

    private void assertPersistedValidity(
            UUID offerId) {

        ValidityTimestamps validity =
                readValidity(offerId);

        assertNotNull(validity);

        assertNotNull(
                validity.issuedAt()
        );

        assertNotNull(
                validity.expiresAt()
        );

        assertTrue(
                validity.expiresAt()
                        .isAfter(validity.issuedAt())
        );

        assertEquals(
                Duration.ofDays(
                        validityPolicy.getValidityDays()
                ),
                Duration.between(
                        validity.issuedAt(),
                        validity.expiresAt()
                )
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "issuance-rollback-"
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
                "Issuance transaction rollback verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // DATABASE STATUS VERIFICATION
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

    // ==========================================
    // FINANCIAL INTEGRITY VERIFICATION
    // ==========================================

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
