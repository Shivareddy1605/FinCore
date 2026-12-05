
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
class LoanOfferIssuanceConcurrencyTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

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

    private record IssuanceResult(
            UUID staffId,
            UUID offerId,
            boolean successful,
            String message
    ) {
    }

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

        adminId = createUser("ADMIN");

        operationsId = createUser("OPERATIONS");

        applicationId = createApprovedApplication();
    }

    // ==========================================
    // TEST 1: CONCURRENT ISSUANCE OF SAME OFFER
    // ==========================================

    @Test
    void onlyOneStaffMemberCanIssueSameOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        UUID offerId = draft.getId();

        List<IssuanceResult> results =
                executeConcurrentIssuance(
                        offerId,
                        offerId
                );

        IssuanceResult winner =
                verifySingleSuccessfulIssuance(
                        results,
                        "Only draft loan offers can be issued"
                );

        assertEquals(
                "ISSUED",
                getPersistedStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                winner.staffId(),
                getIssuanceActor(offerId)
        );

        assertEquals(
                1L,
                applicationActiveOfferCount()
        );

        assertFinancialIntegrity(offerId);

        assertApplicationApproved();

        printResults(
                "SAME OFFER CONCURRENT ISSUANCE",
                results
        );
    }

    // ==========================================
    // TEST 2: DIFFERENT OFFER VERSIONS
    // ==========================================

    @Test
    void onlyOneOfferVersionCanBeIssuedPerApplication()
            throws Exception {

        LoanOffer firstOffer = createDraft();

        LoanOffer secondOffer = createDraft();

        assertEquals(1, firstOffer.getVersion());

        assertEquals(2, secondOffer.getVersion());

        List<IssuanceResult> results =
                executeConcurrentIssuance(
                        firstOffer.getId(),
                        secondOffer.getId()
                );

        IssuanceResult winner =
                verifySingleSuccessfulIssuance(
                        results,
                        "Application already has an issued or accepted offer"
                );

        IssuanceResult loser =
                results.stream()
                        .filter(result ->
                                !result.successful())
                        .findFirst()
                        .orElseThrow();

        UUID issuedOfferId = winner.offerId();

        UUID rejectedOfferId = loser.offerId();

        assertNotEquals(
                issuedOfferId,
                rejectedOfferId
        );

        assertEquals(
                "ISSUED",
                getPersistedStatus(issuedOfferId)
        );

        assertEquals(
                "DRAFT",
                getPersistedStatus(rejectedOfferId)
        );

        assertEquals(
                1L,
                applicationActiveOfferCount()
        );

        assertEquals(
                1L,
                auditCount(issuedOfferId, "ISSUED")
        );

        assertEquals(
                0L,
                auditCount(rejectedOfferId, "ISSUED")
        );

        assertEquals(
                winner.staffId(),
                getIssuanceActor(issuedOfferId)
        );

        assertEquals(
                1L,
                auditCount(
                        firstOffer.getId(),
                        "DRAFT_CREATED"
                )
        );

        assertEquals(
                1L,
                auditCount(
                        secondOffer.getId(),
                        "DRAFT_CREATED"
                )
        );

        assertFinancialIntegrity(firstOffer.getId());

        assertFinancialIntegrity(secondOffer.getId());

        assertApplicationApproved();

        printResults(
                "DIFFERENT OFFER VERSION CONCURRENCY",
                results
        );

        System.out.println(
                "Winning offer status: ISSUED"
        );

        System.out.println(
                "Rejected offer status: DRAFT"
        );
    }

    // ==========================================
    // CONCURRENT EXECUTION
    // ==========================================

    private List<IssuanceResult>
            executeConcurrentIssuance(
                    UUID firstOfferId,
                    UUID secondOfferId)
                    throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            Future<IssuanceResult> firstFuture =
                    executor.submit(
                            () -> attemptIssuance(
                                    adminId,
                                    firstOfferId,
                                    ready,
                                    start
                            )
                    );

            Future<IssuanceResult> secondFuture =
                    executor.submit(
                            () -> attemptIssuance(
                                    operationsId,
                                    secondOfferId,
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

            IssuanceResult firstResult =
                    firstFuture.get(
                            30,
                            TimeUnit.SECONDS
                    );

            IssuanceResult secondResult =
                    secondFuture.get(
                            30,
                            TimeUnit.SECONDS
                    );

            return List.of(
                    firstResult,
                    secondResult
            );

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

    private IssuanceResult attemptIssuance(
            UUID staffId,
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

            LoanOffer issued =
                    offerService.issueOffer(
                            staffId,
                            offerId
                    );

            assertEquals(
                    offerId,
                    issued.getId()
            );

            assertEquals(
                    "ISSUED",
                    issued.getStatus()
            );

            return new IssuanceResult(
                    staffId,
                    offerId,
                    true,
                    "SUCCESS"
            );

        } catch (ResponseStatusException exception) {

            assertEquals(
                    HttpStatus.CONFLICT,
                    exception.getStatusCode()
            );

            return new IssuanceResult(
                    staffId,
                    offerId,
                    false,
                    exception.getReason()
            );
        }
    }

    private IssuanceResult verifySingleSuccessfulIssuance(
            List<IssuanceResult> results,
            String expectedConflictReason) {

        assertEquals(2, results.size());

        long successes = results.stream()
                .filter(IssuanceResult::successful)
                .count();

        long rejections = results.stream()
                .filter(result ->
                        !result.successful())
                .count();

        assertEquals(
                1L,
                successes,
                "Exactly one issuance must succeed"
        );

        assertEquals(
                1L,
                rejections,
                "Exactly one issuance must be rejected"
        );

        IssuanceResult loser =
                results.stream()
                        .filter(result ->
                                !result.successful())
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                expectedConflictReason,
                loser.message()
        );

        return results.stream()
                .filter(IssuanceResult::successful)
                .findFirst()
                .orElseThrow();
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "issuance-concurrency-"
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
                "Concurrent issuance verification"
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

    private long applicationActiveOfferCount() {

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

    private void printResults(
            String scenario,
            List<IssuanceResult> results) {

        System.out.println();

        System.out.println(
                "=== " + scenario + " ==="
        );

        for (IssuanceResult result : results) {

            System.out.println(
                    "Staff ID: " + result.staffId()
            );

            System.out.println(
                    "Offer ID: " + result.offerId()
            );

            System.out.println(
                    "Result: " + result.message()
            );
        }

        System.out.println(
                "Successful requests: 1"
        );

        System.out.println(
                "Rejected requests: 1"
        );

        System.out.println(
                "Active offers: "
                        + applicationActiveOfferCount()
        );

        System.out.println(
                "Issuance audit: VERIFIED"
        );

        System.out.println(
                "Financial integrity: VERIFIED"
        );

        System.out.println(
                "Application status: APPROVED"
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
