
package com.fincore.api.service;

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
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferAcceptanceConcurrencyTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID otherBorrowerId;
    private UUID staffId;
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

    private record AcceptanceResult(
            UUID actorId,
            UUID offerId,
            boolean successful,
            int statusCode,
            String message
    ) {
    }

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

        otherBorrowerId = createUser("BORROWER");

        staffId = createUser("OPERATIONS");

        applicationId = createApprovedApplication();
    }

    // ==========================================
    // TEST 1: DUPLICATE CONCURRENT ACCEPTANCE
    // ==========================================

    @Test
    void onlyOneConcurrentAcceptanceCanSucceed()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        assertEquals(
                "ISSUED",
                getPersistedStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        List<AcceptanceResult> results =
                executeConcurrentAcceptance(
                        borrowerId,
                        borrowerId,
                        offerId
                );

        assertEquals(
                1L,
                results.stream()
                        .filter(AcceptanceResult::successful)
                        .count()
        );

        AcceptanceResult rejected =
                results.stream()
                        .filter(result ->
                                !result.successful())
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                HttpStatus.CONFLICT.value(),
                rejected.statusCode()
        );

        assertEquals(
                "Only issued loan offers can be accepted",
                rejected.message()
        );

        assertCommittedAcceptance(offerId);

        printResults(
                "DUPLICATE CONCURRENT ACCEPTANCE",
                results
        );
    }

    // ==========================================
    // TEST 2: OWNER VS UNAUTHORIZED BORROWER
    // ==========================================

    @Test
    void onlyOwnerCanAcceptDuringConcurrentRequests()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        List<AcceptanceResult> results =
                executeConcurrentAcceptance(
                        borrowerId,
                        otherBorrowerId,
                        offerId
                );

        AcceptanceResult ownerResult =
                results.stream()
                        .filter(result ->
                                borrowerId.equals(
                                        result.actorId()))
                        .findFirst()
                        .orElseThrow();

        AcceptanceResult unauthorizedResult =
                results.stream()
                        .filter(result ->
                                otherBorrowerId.equals(
                                        result.actorId()))
                        .findFirst()
                        .orElseThrow();

        assertTrue(ownerResult.successful());

        assertFalse(
                unauthorizedResult.successful()
        );

        assertEquals(
                HttpStatus.NOT_FOUND.value(),
                unauthorizedResult.statusCode()
        );

        assertEquals(
                "Loan offer not found",
                unauthorizedResult.message()
        );

        assertCommittedAcceptance(offerId);

        Long unauthorizedAudits =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND performed_by = ?
                          AND action = 'ACCEPTED'
                        """,
                        Long.class,
                        offerId,
                        otherBorrowerId
                );

        assertNotNull(unauthorizedAudits);

        assertEquals(
                0L,
                unauthorizedAudits.longValue()
        );

        printResults(
                "CONCURRENT OWNERSHIP PROTECTION",
                results
        );

        System.out.println(
                "Unauthorized acceptance audits: 0"
        );
    }

    // ==========================================
    // CONCURRENT EXECUTION
    // ==========================================

    private List<AcceptanceResult>
            executeConcurrentAcceptance(
                    UUID firstActor,
                    UUID secondActor,
                    UUID offerId)
                    throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            Future<AcceptanceResult> firstFuture =
                    executor.submit(
                            () -> attemptAcceptance(
                                    firstActor,
                                    offerId,
                                    ready,
                                    start
                            )
                    );

            Future<AcceptanceResult> secondFuture =
                    executor.submit(
                            () -> attemptAcceptance(
                                    secondActor,
                                    offerId,
                                    ready,
                                    start
                            )
                    );

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Both worker threads must be ready"
            );

            start.countDown();

            AcceptanceResult first =
                    firstFuture.get(
                            30,
                            TimeUnit.SECONDS
                    );

            AcceptanceResult second =
                    secondFuture.get(
                            30,
                            TimeUnit.SECONDS
                    );

            return List.of(first, second);

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Worker threads must terminate"
            );
        }
    }

    private AcceptanceResult attemptAcceptance(
            UUID actorId,
            UUID offerId,
            CountDownLatch ready,
            CountDownLatch start)
            throws InterruptedException {

        ready.countDown();

        if (!start.await(
                10,
                TimeUnit.SECONDS)) {

            throw new IllegalStateException(
                    "Concurrent start signal timed out"
            );
        }

        try {

            LoanOffer accepted =
                    offerService.acceptOffer(
                            actorId,
                            offerId
                    );

            assertEquals(
                    offerId,
                    accepted.getId()
            );

            assertEquals(
                    "ACCEPTED",
                    accepted.getStatus()
            );

            return new AcceptanceResult(
                    actorId,
                    offerId,
                    true,
                    HttpStatus.OK.value(),
                    "SUCCESS"
            );

        } catch (ResponseStatusException exception) {

            return new AcceptanceResult(
                    actorId,
                    offerId,
                    false,
                    exception.getStatusCode().value(),
                    exception.getReason()
            );
        }
    }

    // ==========================================
    // COMMITTED DATABASE VERIFICATION
    // ==========================================

    private void assertCommittedAcceptance(
            UUID offerId) {

        assertEquals(
                "ACCEPTED",
                getPersistedStatus(offerId)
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

        UUID acceptanceActor =
                jdbcTemplate.queryForObject(
                        """
                        SELECT performed_by
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND action = 'ACCEPTED'
                        """,
                        UUID.class,
                        offerId
                );

        assertEquals(
                borrowerId,
                acceptanceActor
        );

        Long activeOffers =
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

        assertNotNull(activeOffers);

        assertEquals(
                1L,
                activeOffers.longValue()
        );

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

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "acceptance-concurrency-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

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
                "Concurrent acceptance verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );

        return offerService.issueOffer(
                staffId,
                draft.getId()
        );
    }

    // ==========================================
    // TEST REPORTING
    // ==========================================

    private void printResults(
            String scenario,
            List<AcceptanceResult> results) {

        System.out.println();

        System.out.println(
                "=== " + scenario + " ==="
        );

        for (AcceptanceResult result : results) {

            System.out.println(
                    "Actor ID: " + result.actorId()
            );

            System.out.println(
                    "Status code: " + result.statusCode()
            );

            System.out.println(
                    "Result: " + result.message()
            );
        }

        System.out.println(
                "Successful acceptance requests: "
                        + results.stream()
                                .filter(
                                    AcceptanceResult::successful)
                                .count()
        );

        System.out.println(
                "Rejected acceptance requests: "
                        + results.stream()
                                .filter(result ->
                                    !result.successful())
                                .count()
        );

        System.out.println(
                "Final committed status: ACCEPTED"
        );

        System.out.println(
                "Committed ACCEPTED audit events: 1"
        );

        System.out.println(
                "Borrower ownership: VERIFIED"
        );

        System.out.println(
                "Financial integrity: VERIFIED"
        );

        System.out.println(
                "===================================="
        );
    }

    /*
     * Committed fixtures are intentionally retained
     * because audit and repayment schedule records
     * are immutable.
     *
     * TODO: Disposable test database isolation.
     */
}
