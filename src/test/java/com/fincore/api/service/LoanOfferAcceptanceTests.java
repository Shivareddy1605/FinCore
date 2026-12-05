
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.repository.LoanOfferRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferAcceptanceTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID otherBorrowerId;
    private UUID adminId;
    private UUID operationsId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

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

        otherBorrowerId =
                createUser("BORROWER", "ACTIVE");

        adminId = createUser("ADMIN", "ACTIVE");

        operationsId =
                createUser("OPERATIONS", "ACTIVE");

        applicationId = createApprovedApplication();
    }

    // ==========================================
    // TEST 1: SUCCESSFUL BORROWER ACCEPTANCE
    // ==========================================

    @Test
    void ownerCanAcceptIssuedOffer() {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        LoanOffer accepted =
                offerService.acceptOffer(
                        borrowerId,
                        offerId
                );

        assertEquals(offerId, accepted.getId());

        assertTrue(accepted.isAccepted());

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

        assertFinancialIntegrity(offerId);

        assertApplicationApproved();

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 2: CROSS-BORROWER OWNERSHIP
    // ==========================================

    @Test
    void anotherBorrowerCannotAcceptOffer() {

        LoanOffer issued = createIssuedOffer();

        ResponseStatusException exception =
                assertRejected(
                        HttpStatus.NOT_FOUND,
                        () -> offerService.acceptOffer(
                                otherBorrowerId,
                                issued.getId()
                        )
                );

        assertEquals(
                "Loan offer not found",
                exception.getReason()
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 3: DISABLED BORROWER
    // ==========================================

    @Test
    void disabledBorrowerCannotAcceptOffer() {

        LoanOffer issued = createIssuedOffer();

        UserAccount borrower =
                userRepository.findById(borrowerId)
                        .orElseThrow();

        borrower.setStatus("DISABLED");

        userRepository.saveAndFlush(borrower);

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.acceptOffer(
                        borrowerId,
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 4: ADMIN AUTHORIZATION
    // ==========================================

    @Test
    void adminCannotAcceptBorrowerOffer() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.acceptOffer(
                        adminId,
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 5: OPERATIONS AUTHORIZATION
    // ==========================================

    @Test
    void operationsStaffCannotAcceptBorrowerOffer() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.acceptOffer(
                        operationsId,
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 6: NONEXISTENT BORROWER
    // ==========================================

    @Test
    void nonexistentBorrowerCannotAcceptOffer() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.acceptOffer(
                        UUID.randomUUID(),
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 7: MISSING BORROWER ID
    // ==========================================

    @Test
    void missingBorrowerIdIsRejected() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.acceptOffer(
                        null,
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // TEST 8: MISSING OFFER ID
    // ==========================================

    @Test
    void missingOfferIdIsRejected() {

        assertRejected(
                HttpStatus.BAD_REQUEST,
                () -> offerService.acceptOffer(
                        borrowerId,
                        null
                )
        );
    }

    // ==========================================
    // TEST 9: NONEXISTENT OFFER
    // ==========================================

    @Test
    void nonexistentOfferIsRejected() {

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> offerService.acceptOffer(
                        borrowerId,
                        UUID.randomUUID()
                )
        );
    }

    // ==========================================
    // TEST 10: DRAFT OFFER
    // ==========================================

    @Test
    void draftOfferCannotBeAccepted() {

        LoanOffer draft = createDraft();

        ResponseStatusException exception =
                assertRejected(
                        HttpStatus.CONFLICT,
                        () -> offerService.acceptOffer(
                                borrowerId,
                                draft.getId()
                        )
                );

        assertEquals(
                "Only issued loan offers can be accepted",
                exception.getReason()
        );

        assertNotAccepted(
                draft.getId(),
                "DRAFT"
        );
    }

    // ==========================================
    // TEST 11: DUPLICATE ACCEPTANCE
    // ==========================================

    @Test
    void duplicateAcceptanceIsRejected() {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.acceptOffer(
                        borrowerId,
                        offerId
                )
        );

        assertEquals(
                "ACCEPTED",
                getPersistedStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );

        assertFinancialIntegrity(offerId);
    }

    // ==========================================
    // TESTS 12-13: EXPIRED AND WITHDRAWN OFFERS
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "EXPIRED",
            "WITHDRAWN"
    })
    void terminalOfferCannotBeAccepted(
            String terminalStatus) {

        LoanOffer issued = createIssuedOffer();

        // Direct lifecycle transition for test fixture.
        // Expiration and withdrawal services are pending.

        if ("EXPIRED".equals(terminalStatus)) {

            issued.expire();

        } else {

            issued.withdraw();
        }

        offerRepository.saveAndFlush(issued);

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.acceptOffer(
                        borrowerId,
                        issued.getId()
                )
        );

        assertNotAccepted(
                issued.getId(),
                terminalStatus
        );

        assertEquals(
                0L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 14: ACCEPTANCE AUDIT HISTORY
    // ==========================================

    @Test
    void acceptancePreservesCompleteAuditHistory() {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertEquals(
                1L,
                auditCount(
                        offerId,
                        "DRAFT_CREATED"
                )
        );

        assertEquals(
                1L,
                auditCount(
                        offerId,
                        "ISSUED"
                )
        );

        assertEquals(
                1L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertEquals(
                adminId,
                getAuditActor(
                        offerId,
                        "DRAFT_CREATED"
                )
        );

        assertEquals(
                operationsId,
                getAuditActor(
                        offerId,
                        "ISSUED"
                )
        );

        assertEquals(
                borrowerId,
                getAuditActor(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertFinancialIntegrity(offerId);

        assertApplicationApproved();

        System.out.println();

        System.out.println(
                "=== ACCEPTANCE AUDIT VERIFIED ==="
        );

        System.out.println("DRAFT_CREATED events: 1");

        System.out.println("ISSUED events: 1");

        System.out.println("ACCEPTED events: 1");

        System.out.println("Audit actors: VERIFIED");

        System.out.println("Financial terms: PRESERVED");

        System.out.println("Repayment schedule: PRESERVED");

        System.out.println("=================================");
    }

    // ==========================================
    // TEST 15: ACCEPTANCE BLOCKS NEW ISSUANCE
    // ==========================================

    @Test
    void acceptedOfferBlocksAnotherOfferVersion() {

        LoanOffer first = createIssuedOffer();

        LoanOffer second = createDraft();

        offerService.acceptOffer(
                borrowerId,
                first.getId()
        );

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.issueOffer(
                        operationsId,
                        second.getId()
                )
        );

        assertEquals(
                "ACCEPTED",
                getPersistedStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getPersistedStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount()
        );

        assertEquals(
                1L,
                auditCount(
                        first.getId(),
                        "ACCEPTED"
                )
        );

        assertEquals(
                0L,
                auditCount(
                        second.getId(),
                        "ISSUED"
                )
        );

        assertFinancialIntegrity(first.getId());

        assertFinancialIntegrity(second.getId());
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(
            String role,
            String status) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "acceptance-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus(status);

        userRepository.saveAndFlush(user);

        return id;
    }

    private UUID createApprovedApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Loan offer acceptance verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                adminId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = createDraft();

        return offerService.issueOffer(
                operationsId,
                draft.getId()
        );
    }

    // ==========================================
    // ASSERTION HELPERS
    // ==========================================

    private ResponseStatusException assertRejected(
            HttpStatus expectedStatus,
            Runnable operation) {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        operation::run
                );

        assertEquals(
                expectedStatus,
                exception.getStatusCode()
        );

        return exception;
    }

    private void assertNotAccepted(
            UUID offerId,
            String expectedStatus) {

        assertEquals(
                expectedStatus,
                getPersistedStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertFinancialIntegrity(offerId);
    }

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

    private long activeOfferCount() {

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

    private void assertApplicationApproved() {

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

    private void assertFinancialIntegrity(UUID offerId) {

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
