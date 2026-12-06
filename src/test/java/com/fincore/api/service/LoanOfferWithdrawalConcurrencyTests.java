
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferWithdrawalConcurrencyTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID staffId;
    private UUID adminId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String INVALID_WITHDRAWAL =
            "Only draft or issued loan offers can be withdrawn";

    private enum Operation {
        WITHDRAW,
        ACCEPT,
        ISSUE
    }

    private record OperationResult(
            Operation operation,
            UUID actorId,
            boolean successful,
            int statusCode,
            String message) {
    }

    private record ValiditySnapshot(
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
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

        staffId = createUser("OPERATIONS");

        adminId = createUser("ADMIN");

        applicationId = createApprovedApplication();
    }

    // ==========================================
    // TEST 1: CONCURRENT DRAFT WITHDRAWAL
    // ==========================================

    @Test
    void onlyOneConcurrentDraftWithdrawalCanSucceed()
            throws Exception {

        UUID offerId = createDraft();

        verifyDuplicateWithdrawal(offerId);

        ValiditySnapshot validity =
                readValidity(offerId);

        assertNull(validity.issuedAt());

        assertNull(validity.expiresAt());

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 2: CONCURRENT ISSUED WITHDRAWAL
    // ==========================================

    @Test
    void onlyOneConcurrentIssuedWithdrawalCanSucceed()
            throws Exception {

        UUID offerId = createIssuedOffer();

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        verifyDuplicateWithdrawal(offerId);

        assertEquals(
                originalValidity,
                readValidity(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 3: WITHDRAWAL VS ACCEPTANCE
    // ==========================================

    @Test
    void withdrawalAndAcceptanceCannotBothSucceed()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Map<String, Object> originalContract =
                readContract(offerId);

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.WITHDRAW,
                        staffId,
                        Operation.ACCEPT,
                        borrowerId,
                        offerId
                );

        assertEquals(
                1L,
                successfulCount(results)
        );

        OperationResult withdrawal = results.get(0);

        OperationResult acceptance = results.get(1);

        if (withdrawal.successful()) {

            assertConflict(
                    acceptance,
                    "Only issued loan offers can be accepted"
            );

            assertEquals(
                    "WITHDRAWN",
                    readStatus(offerId)
            );

            assertEquals(
                    1L,
                    auditCount(offerId, "WITHDRAWN")
            );

            assertEquals(
                    0L,
                    auditCount(offerId, "ACCEPTED")
            );

            assertEquals(
                    staffId,
                    auditActor(offerId, "WITHDRAWN")
            );

            assertEquals(0L, activeOfferCount());

        } else {

            assertTrue(acceptance.successful());

            assertConflict(
                    withdrawal,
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

            assertEquals(
                    0L,
                    auditCount(offerId, "WITHDRAWN")
            );

            assertEquals(
                    borrowerId,
                    auditActor(offerId, "ACCEPTED")
            );

            assertEquals(1L, activeOfferCount());
        }

        assertEquals(
                originalValidity,
                readValidity(offerId)
        );

        assertContractAndSchedulePreserved(
                offerId,
                originalContract,
                originalSchedule
        );

        assertAuditsPreserved(
                offerId,
                originalAudits,
                1
        );

        printResults(
                "WITHDRAWAL VS ACCEPTANCE",
                offerId,
                results
        );
    }

    // ==========================================
    // TEST 4: WITHDRAWAL VS ISSUANCE
    // ==========================================

    @Test
    void concurrentIssuanceAndWithdrawalAreSerialized()
            throws Exception {

        UUID offerId = createDraft();

        Map<String, Object> originalContract =
                readContract(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.WITHDRAW,
                        adminId,
                        Operation.ISSUE,
                        staffId,
                        offerId
                );

        OperationResult withdrawal = results.get(0);

        OperationResult issuance = results.get(1);

        // Withdrawal must succeed in either order.
        //
        // Order A:
        // DRAFT -> WITHDRAWN
        // Issuance is subsequently rejected.
        //
        // Order B:
        // DRAFT -> ISSUED -> WITHDRAWN
        // Both operations legitimately succeed.

        assertTrue(
                withdrawal.successful(),
                "Withdrawal must succeed in either order"
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                adminId,
                auditActor(offerId, "WITHDRAWN")
        );

        ValiditySnapshot validity =
                readValidity(offerId);

        if (issuance.successful()) {

            assertEquals(
                    2L,
                    successfulCount(results)
            );

            assertEquals(
                    1L,
                    auditCount(offerId, "ISSUED")
            );

            assertEquals(
                    staffId,
                    auditActor(offerId, "ISSUED")
            );

            assertNotNull(validity.issuedAt());

            assertNotNull(validity.expiresAt());

            assertTrue(
                    validity.expiresAt()
                            .isAfter(validity.issuedAt())
            );

            assertAuditsPreserved(
                    offerId,
                    originalAudits,
                    2
            );

        } else {

            assertEquals(
                    1L,
                    successfulCount(results)
            );

            assertConflict(
                    issuance,
                    "Only draft loan offers can be issued"
            );

            assertEquals(
                    0L,
                    auditCount(offerId, "ISSUED")
            );

            assertNull(validity.issuedAt());

            assertNull(validity.expiresAt());

            assertAuditsPreserved(
                    offerId,
                    originalAudits,
                    1
            );
        }

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(0L, activeOfferCount());

        assertContractAndSchedulePreserved(
                offerId,
                originalContract,
                originalSchedule
        );

        printResults(
                "WITHDRAWAL VS ISSUANCE",
                offerId,
                results
        );
    }

    // ==========================================
    // TEST 5: CONCURRENT AUTHORIZATION
    // ==========================================

    @Test
    void onlyAuthorizedStaffCanWithdrawConcurrently()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Map<String, Object> originalContract =
                readContract(offerId);

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.WITHDRAW,
                        staffId,
                        Operation.WITHDRAW,
                        borrowerId,
                        offerId
                );

        OperationResult authorized = results.get(0);

        OperationResult unauthorized = results.get(1);

        assertTrue(authorized.successful());

        assertFalse(unauthorized.successful());

        assertEquals(
                HttpStatus.FORBIDDEN.value(),
                unauthorized.statusCode()
        );

        assertEquals(
                "Active operations or admin account required",
                unauthorized.message()
        );

        assertEquals(
                1L,
                successfulCount(results)
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                staffId,
                auditActor(offerId, "WITHDRAWN")
        );

        Long unauthorizedAudits =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND performed_by = ?
                          AND action = 'WITHDRAWN'
                        """,
                        Long.class,
                        offerId,
                        borrowerId
                );

        assertEquals(
                Long.valueOf(0),
                unauthorizedAudits
        );

        assertEquals(0L, activeOfferCount());

        assertEquals(
                originalValidity,
                readValidity(offerId)
        );

        assertContractAndSchedulePreserved(
                offerId,
                originalContract,
                originalSchedule
        );

        assertAuditsPreserved(
                offerId,
                originalAudits,
                1
        );

        printResults(
                "CONCURRENT WITHDRAWAL AUTHORIZATION",
                offerId,
                results
        );
    }

    // ==========================================
    // DUPLICATE WITHDRAWAL VERIFICATION
    // ==========================================

    private void verifyDuplicateWithdrawal(
            UUID offerId) throws Exception {

        Map<String, Object> originalContract =
                readContract(offerId);

        ValiditySnapshot originalValidity =
                readValidity(offerId);

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        List<Map<String, Object>> originalAudits =
                readAudits(offerId);

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.WITHDRAW,
                        staffId,
                        Operation.WITHDRAW,
                        adminId,
                        offerId
                );

        assertEquals(
                1L,
                successfulCount(results)
        );

        OperationResult successful =
                results.stream()
                        .filter(OperationResult::successful)
                        .findFirst()
                        .orElseThrow();

        OperationResult rejected =
                results.stream()
                        .filter(result -> !result.successful())
                        .findFirst()
                        .orElseThrow();

        assertConflict(
                rejected,
                INVALID_WITHDRAWAL
        );

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                successful.actorId(),
                auditActor(offerId, "WITHDRAWN")
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                originalValidity,
                readValidity(offerId)
        );

        assertEquals(0L, activeOfferCount());

        assertContractAndSchedulePreserved(
                offerId,
                originalContract,
                originalSchedule
        );

        assertAuditsPreserved(
                offerId,
                originalAudits,
                1
        );

        printResults(
                "DUPLICATE CONCURRENT WITHDRAWAL",
                offerId,
                results
        );
    }

    // ==========================================
    // CONCURRENT EXECUTION
    // ==========================================

    private List<OperationResult>
            executeConcurrentOperations(
                    Operation firstOperation,
                    UUID firstActor,
                    Operation secondOperation,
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

            Future<OperationResult> firstFuture =
                    executor.submit(
                            () -> attemptOperation(
                                    firstOperation,
                                    firstActor,
                                    offerId,
                                    ready,
                                    start
                            )
                    );

            Future<OperationResult> secondFuture =
                    executor.submit(
                            () -> attemptOperation(
                                    secondOperation,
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

            OperationResult first =
                    firstFuture.get(
                            30,
                            TimeUnit.SECONDS
                    );

            OperationResult second =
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

    private OperationResult attemptOperation(
            Operation operation,
            UUID actorId,
            UUID offerId,
            CountDownLatch ready,
            CountDownLatch start)
            throws InterruptedException {

        ready.countDown();

        if (!start.await(10, TimeUnit.SECONDS)) {

            throw new IllegalStateException(
                    "Concurrent start signal timed out"
            );
        }

        try {

            LoanOffer result = switch (operation) {

                case WITHDRAW ->
                        offerService.withdrawOffer(
                                actorId,
                                offerId
                        );

                case ACCEPT ->
                        offerService.acceptOffer(
                                actorId,
                                offerId
                        );

                case ISSUE ->
                        offerService.issueOffer(
                                actorId,
                                offerId
                        );
            };

            String expectedStatus = switch (operation) {

                case WITHDRAW -> "WITHDRAWN";

                case ACCEPT -> "ACCEPTED";

                case ISSUE -> "ISSUED";
            };

            assertEquals(
                    offerId,
                    result.getId()
            );

            assertEquals(
                    expectedStatus,
                    result.getStatus()
            );

            return new OperationResult(
                    operation,
                    actorId,
                    true,
                    HttpStatus.OK.value(),
                    "SUCCESS"
            );

        } catch (ResponseStatusException exception) {

            return new OperationResult(
                    operation,
                    actorId,
                    false,
                    exception.getStatusCode().value(),
                    exception.getReason()
            );
        }
    }

    // ==========================================
    // OPERATION RESULT VERIFICATION
    // ==========================================

    private long successfulCount(
            List<OperationResult> results) {

        return results.stream()
                .filter(OperationResult::successful)
                .count();
    }

    private void assertConflict(
            OperationResult result,
            String expectedMessage) {

        assertFalse(result.successful());

        assertEquals(
                HttpStatus.CONFLICT.value(),
                result.statusCode()
        );

        assertEquals(
                expectedMessage,
                result.message()
        );
    }

    // ==========================================
    // CONTRACT AND SCHEDULE PRESERVATION
    // ==========================================

    private void assertContractAndSchedulePreserved(
            UUID offerId,
            Map<String, Object> originalContract,
            List<Map<String, Object>> originalSchedule) {

        assertEquals(
                originalContract,
                readContract(offerId)
        );

        assertEquals(
                TENURE,
                originalSchedule.size()
        );

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                "APPROVED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_applications
                        WHERE id = ?
                        """,
                        String.class,
                        applicationId
                )
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );
    }

    private void assertAuditsPreserved(
            UUID offerId,
            List<Map<String, Object>> originalAudits,
            int expectedNewAudits) {

        List<Map<String, Object>> currentAudits =
                readAudits(offerId);

        assertEquals(
                originalAudits.size() + expectedNewAudits,
                currentAudits.size()
        );

        assertTrue(
                currentAudits.containsAll(originalAudits)
        );
    }

    // ==========================================
    // COMMITTED DATABASE VERIFICATION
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
                    created_at
                FROM loan_offers
                WHERE id = ?
                """,
                offerId
        );
    }

    private ValiditySnapshot readValidity(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT issued_at, expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) ->
                        new ValiditySnapshot(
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
    // ACCOUNT AND APPLICATION FIXTURES
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "withdrawal-concurrency-"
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
                "Concurrent withdrawal verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // TEST REPORTING
    // ==========================================

    private void printResults(
            String scenario,
            UUID offerId,
            List<OperationResult> results) {

        System.out.println();

        System.out.println(
                "=== " + scenario + " ==="
        );

        for (OperationResult result : results) {

            System.out.println(
                    "Operation: " + result.operation()
            );

            System.out.println(
                    "Actor: " + result.actorId()
            );

            System.out.println(
                    "Status code: " + result.statusCode()
            );

            System.out.println(
                    "Result: " + result.message()
            );
        }

        System.out.println(
                "Successful operations: "
                        + successfulCount(results)
        );

        System.out.println(
                "Final committed status: "
                        + readStatus(offerId)
        );

        System.out.println(
                "WITHDRAWN audit events: "
                        + auditCount(offerId, "WITHDRAWN")
        );

        System.out.println(
                "ACCEPTED audit events: "
                        + auditCount(offerId, "ACCEPTED")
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
