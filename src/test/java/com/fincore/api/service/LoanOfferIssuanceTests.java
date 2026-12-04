
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferIssuanceTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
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

        adminId = createUser("ADMIN", "ACTIVE");

        operationsId = createUser("OPERATIONS", "ACTIVE");

        applicationId = createApplication("APPROVED");
    }

    // ==========================================
    // SUCCESSFUL ISSUANCE
    // ==========================================

    // TEST 1

    @Test
    void adminCanIssueValidDraftOffer() {

        LoanOffer draft = createDraft();

        LoanOffer issued = offerService.issueOffer(
                adminId,
                draft.getId()
        );

        assertEquals(draft.getId(), issued.getId());

        assertEquals("ISSUED", issued.getStatus());

        assertEquals(
                "ISSUED",
                getPersistedStatus(issued.getId())
        );

        assertFinancialIntegrity(issued.getId());

        assertEquals(
                1L,
                auditCount(issued.getId(), "ISSUED")
        );

        assertEquals(
                adminId,
                getIssuanceActor(issued.getId())
        );
    }

    // TEST 2

    @Test
    void operationsStaffCanIssueValidDraftOffer() {

        LoanOffer draft = createDraft();

        LoanOffer issued = offerService.issueOffer(
                operationsId,
                draft.getId()
        );

        assertTrue(issued.isIssued());

        assertEquals(
                "ISSUED",
                getPersistedStatus(issued.getId())
        );

        assertEquals(
                operationsId,
                getIssuanceActor(issued.getId())
        );

        assertEquals(
                1L,
                auditCount(issued.getId(), "ISSUED")
        );

        assertFinancialIntegrity(issued.getId());
    }

    // ==========================================
    // STAFF AUTHORIZATION
    // ==========================================

    // TEST 3

    @Test
    void borrowerCannotIssueLoanOffer() {

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.issueOffer(
                        borrowerId,
                        draft.getId()
                )
        );

        assertUnissued(draft.getId());
    }

    // TEST 4

    @Test
    void inactiveStaffCannotIssueLoanOffer() {

        UUID inactiveStaffId =
                createUser("OPERATIONS", "DISABLED");

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.issueOffer(
                        inactiveStaffId,
                        draft.getId()
                )
        );

        assertUnissued(draft.getId());
    }

    // TEST 5

    @Test
    void nonexistentStaffCannotIssueLoanOffer() {

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.issueOffer(
                        UUID.randomUUID(),
                        draft.getId()
                )
        );

        assertUnissued(draft.getId());
    }

    // TEST 6

    @Test
    void missingStaffIdIsRejected() {

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> offerService.issueOffer(
                        null,
                        draft.getId()
                )
        );

        assertUnissued(draft.getId());
    }

    // ==========================================
    // REQUEST VALIDATION
    // ==========================================

    // TEST 7

    @Test
    void missingOfferIdIsRejected() {

        assertRejected(
                HttpStatus.BAD_REQUEST,
                () -> offerService.issueOffer(
                        adminId,
                        null
                )
        );
    }

    // TEST 8

    @Test
    void nonexistentOfferIsRejected() {

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> offerService.issueOffer(
                        adminId,
                        UUID.randomUUID()
                )
        );
    }

    // ==========================================
    // LIFECYCLE PROTECTION
    // ==========================================

    // TEST 9

    @Test
    void duplicateIssuanceIsRejected() {

        LoanOffer draft = createDraft();

        offerService.issueOffer(
                adminId,
                draft.getId()
        );

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.issueOffer(
                        operationsId,
                        draft.getId()
                )
        );

        assertEquals(
                "ISSUED",
                getPersistedStatus(draft.getId())
        );

        assertEquals(
                1L,
                auditCount(draft.getId(), "ISSUED")
        );
    }

    // TEST 10

    @Test
    void withdrawnOfferCannotBeIssued() {

        LoanOffer draft = createDraft();

        draft.withdraw();

        offerRepository.saveAndFlush(draft);

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.issueOffer(
                        adminId,
                        draft.getId()
                )
        );

        assertEquals(
                "WITHDRAWN",
                getPersistedStatus(draft.getId())
        );

        assertEquals(
                0L,
                auditCount(draft.getId(), "ISSUED")
        );
    }

    // TEST 11

    @Test
    void secondOfferCannotBeIssuedForSameApplication() {

        LoanOffer first = createDraft();

        LoanOffer second = createDraft();

        offerService.issueOffer(
                adminId,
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
                "ISSUED",
                getPersistedStatus(first.getId())
        );

        assertUnissued(second.getId());

        assertEquals(
                1L,
                auditCount(first.getId(), "ISSUED")
        );
    }

    // TEST 12

    @Test
    void acceptedOfferBlocksIssuanceOfAnotherVersion() {

        LoanOffer first = createDraft();

        LoanOffer second = createDraft();

        LoanOffer issued = offerService.issueOffer(
                adminId,
                first.getId()
        );

        // Test fixture only:
        // The production acceptance service is not
        // implemented yet.

        issued.accept();

        offerRepository.saveAndFlush(issued);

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

        assertUnissued(second.getId());
    }

    // ==========================================
    // REPAYMENT SCHEDULE PROTECTION
    // ==========================================

    // TEST 13

    @Test
    void offerWithoutRepaymentScheduleCannotBeIssued() {

        LoanOffer historicalDraft =
                createDraftWithoutSchedule();

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.issueOffer(
                        adminId,
                        historicalDraft.getId()
                )
        );

        assertUnissued(historicalDraft.getId());

        assertEquals(
                0L,
                installmentCount(historicalDraft.getId())
        );
    }

    // TEST 14

    @Test
    void offerWithPartialScheduleCannotBeIssued() {

        LoanOffer historicalDraft =
                createDraftWithoutSchedule();

        jdbcTemplate.update(
                """
                INSERT INTO loan_offer_repayment_schedule (
                    id,
                    offer_id,
                    installment_number,
                    opening_balance,
                    installment_amount,
                    principal_amount,
                    interest_amount,
                    closing_balance
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                historicalDraft.getId(),
                1,
                PRINCIPAL,
                new BigDecimal("9000.00"),
                new BigDecimal("8000.00"),
                new BigDecimal("1000.00"),
                new BigDecimal("92000.00")
        );

        assertEquals(
                1L,
                installmentCount(historicalDraft.getId())
        );

        assertRejected(
                HttpStatus.CONFLICT,
                () -> offerService.issueOffer(
                        adminId,
                        historicalDraft.getId()
                )
        );

        assertUnissued(historicalDraft.getId());

        assertEquals(
                1L,
                installmentCount(historicalDraft.getId())
        );
    }

    // ==========================================
    // AUDIT INTEGRITY
    // ==========================================

    // TEST 15

    @Test
    void issuancePreservesDraftCreationAudit() {

        LoanOffer draft = createDraft();

        assertEquals(
                1L,
                auditCount(draft.getId(), "DRAFT_CREATED")
        );

        offerService.issueOffer(
                operationsId,
                draft.getId()
        );

        assertEquals(
                1L,
                auditCount(draft.getId(), "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                auditCount(draft.getId(), "ISSUED")
        );

        assertEquals(
                operationsId,
                getIssuanceActor(draft.getId())
        );

        assertFinancialIntegrity(draft.getId());

        System.out.println();
        System.out.println(
                "=== ISSUANCE AUDIT VERIFIED ===");

        System.out.println("DRAFT_CREATED events: 1");

        System.out.println("ISSUED events: 1");

        System.out.println("Financial terms: PRESERVED");

        System.out.println("Repayment schedule: PRESERVED");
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
                "issuance-" + id + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus(status);

        userRepository.saveAndFlush(user);

        return id;
    }

    private UUID createApplication(String status) {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Loan offer issuance verification");

        application.setStatus(status);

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

    private LoanOffer createDraftWithoutSchedule() {

        LoanOffer offer = new LoanOffer(
                UUID.randomUUID(),
                applicationId,
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                "DRAFT"
        );

        return offerRepository.saveAndFlush(offer);
    }

    // ==========================================
    // ASSERTION HELPERS
    // ==========================================

    private void assertRejected(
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
    }

    private void assertUnissued(UUID offerId) {

        assertEquals(
                "DRAFT",
                getPersistedStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );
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

    private long installmentCount(UUID offerId) {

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

        return count;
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

    private UUID getIssuanceActor(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'ISSUED'
                """,
                UUID.class,
                offerId
        );
    }

    private void assertFinancialIntegrity(UUID offerId) {

        assertEquals(
                (long) TENURE,
                installmentCount(offerId)
        );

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
                            rs.getBigDecimal("principal_amount")
                    );

                    assertMoneyEquals(
                            ANNUAL_RATE,
                            rs.getBigDecimal("annual_interest_rate")
                    );

                    assertEquals(
                            TENURE,
                            rs.getInt("tenure_months")
                    );

                    assertMoneyEquals(
                            TOTAL_INTEREST,
                            rs.getBigDecimal("total_interest")
                    );

                    assertMoneyEquals(
                            TOTAL_REPAYMENT,
                            rs.getBigDecimal("total_repayment")
                    );

                    return Boolean.TRUE;
                },
                offerId
        );

        jdbcTemplate.queryForObject(
                """
                SELECT
                    SUM(principal_amount) AS principal,
                    SUM(interest_amount) AS interest,
                    SUM(installment_amount) AS repayment
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                (rs, rowNum) -> {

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

