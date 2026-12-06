
package com.fincore.api.service;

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
class LoanOfferExpirationConcurrencyTests {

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
    private UUID staffId;
    private UUID adminId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String INVALID_EXPIRATION =
            "Only issued loan offers can be expired";

    private static final String INVALID_WITHDRAWAL =
            "Only draft or issued loan offers can be withdrawn";

    private static final String INVALID_ACCEPTANCE =
            "Only issued loan offers can be accepted";

    private static final String EXPIRED_DEADLINE =
            "Loan offer acceptance deadline has expired";

    private static final String ACTIVE_OFFER_CONFLICT =
            "Application already has an issued or accepted offer";

    private enum Operation {

        EXPIRE,
        WITHDRAW,
        ACCEPT,
        ISSUE
    }

    private record OperationResult(
            Operation operation,
            UUID actorId,
            UUID offerId,
            boolean successful,
            int statusCode,
            String message) {
    }

    private record OfferSnapshot(
            String status,
            Map<String, Object> contract,
            List<Map<String, Object>> schedule,
            List<Map<String, Object>> audits,
            String applicationStatus) {
    }

    @BeforeEach
    void setUp() {

        // Never execute committed fixtures
        // against the main database.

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

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: DUPLICATE CONCURRENT EXPIRATION
    // ==========================================

    @Test
    void onlyOneConcurrentExpirationCanSucceed()
            throws Exception {

        UUID offerId = createOverdueOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.EXPIRE,
                        staffId,
                        offerId,
                        Operation.EXPIRE,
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
                INVALID_EXPIRATION
        );

        assertTerminalTransition(
                offerId,
                original,
                "EXPIRED",
                successful.actorId()
        );

        assertEquals(
                0L,
                activeOfferCount()
        );

        printResults(
                "DUPLICATE CONCURRENT EXPIRATION",
                results
        );
    }

    // ==========================================
    // TEST 2: EXPIRATION VS WITHDRAWAL
    // ==========================================

    @Test
    void concurrentExpirationAndWithdrawalAreSerialized()
            throws Exception {

        UUID offerId = createOverdueOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.EXPIRE,
                        staffId,
                        offerId,
                        Operation.WITHDRAW,
                        adminId,
                        offerId
                );

        OperationResult expiration =
                results.get(0);

        OperationResult withdrawal =
                results.get(1);

        // Both transitions compete for the same
        // issued offer. Exactly one may succeed.

        assertEquals(
                1L,
                successfulCount(results)
        );

        if (expiration.successful()) {

            assertConflict(
                    withdrawal,
                    INVALID_WITHDRAWAL
            );

            assertTerminalTransition(
                    offerId,
                    original,
                    "EXPIRED",
                    staffId
            );

        } else {

            assertTrue(
                    withdrawal.successful()
            );

            assertConflict(
                    expiration,
                    INVALID_EXPIRATION
            );

            assertTerminalTransition(
                    offerId,
                    original,
                    "WITHDRAWN",
                    adminId
            );
        }

        assertEquals(
                0L,
                activeOfferCount()
        );

        printResults(
                "EXPIRATION VS WITHDRAWAL",
                results
        );
    }

    // ==========================================
    // TEST 3: EXPIRATION VS OVERDUE ACCEPTANCE
    // ==========================================

    @Test
    void overdueAcceptanceCannotWinAgainstExpiration()
            throws Exception {

        UUID offerId = createOverdueOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.EXPIRE,
                        staffId,
                        offerId,
                        Operation.ACCEPT,
                        borrowerId,
                        offerId
                );

        OperationResult expiration =
                results.get(0);

        OperationResult acceptance =
                results.get(1);

        // The offer was already overdue before
        // either concurrent request started.

        assertTrue(
                expiration.successful()
        );

        assertFalse(
                acceptance.successful()
        );

        assertEquals(
                HttpStatus.CONFLICT.value(),
                acceptance.statusCode()
        );

        // Acceptance may encounter either:
        //
        // 1. ISSUED with an expired deadline.
        // 2. EXPIRED after expiration commits.

        assertTrue(
                EXPIRED_DEADLINE.equals(
                        acceptance.message()
                )
                || INVALID_ACCEPTANCE.equals(
                        acceptance.message()
                ),
                acceptance.message()
        );

        assertEquals(
                1L,
                successfulCount(results)
        );

        assertTerminalTransition(
                offerId,
                original,
                "EXPIRED",
                staffId
        );

        assertEquals(
                0L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertEquals(
                0L,
                activeOfferCount()
        );

        printResults(
                "EXPIRATION VS OVERDUE ACCEPTANCE",
                results
        );
    }

    // ==========================================
    // TEST 4: EXPIRATION VS REPLACEMENT ISSUANCE
    // ==========================================

    @Test
    void concurrentExpirationAndReplacementIssuanceAreSerialized()
            throws Exception {

        UUID originalOfferId =
                createOverdueOffer();

        UUID replacementId =
                createReplacementDraft();

        OfferSnapshot original =
                readSnapshot(originalOfferId);

        OfferSnapshot replacementBefore =
                readSnapshot(replacementId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.EXPIRE,
                        staffId,
                        originalOfferId,
                        Operation.ISSUE,
                        adminId,
                        replacementId
                );

        OperationResult expiration =
                results.get(0);

        OperationResult issuance =
                results.get(1);

        // Expiration must succeed in both valid
        // serialization orders.

        assertTrue(
                expiration.successful()
        );

        assertTerminalTransition(
                originalOfferId,
                original,
                "EXPIRED",
                staffId
        );

        if (issuance.successful()) {

            // Order A:
            // Original offer expires first.
            // Replacement issuance then succeeds.

            assertEquals(
                    2L,
                    successfulCount(results)
            );

            OfferSnapshot replacementAfter =
                    readSnapshot(replacementId);

            assertEquals(
                    "ISSUED",
                    replacementAfter.status()
            );

            assertEquals(
                    replacementBefore.schedule(),
                    replacementAfter.schedule()
            );

            assertEquals(
                    replacementBefore.applicationStatus(),
                    replacementAfter.applicationStatus()
            );

            assertFinancialTermsPreserved(
                    replacementBefore.contract(),
                    replacementAfter.contract()
            );

            assertEquals(
                    replacementBefore.audits().size() + 1,
                    replacementAfter.audits().size()
            );

            assertTrue(
                    replacementAfter.audits()
                            .containsAll(
                                    replacementBefore.audits()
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
                    adminId,
                    auditActor(
                            replacementId,
                            "ISSUED"
                    )
            );

            OffsetDateTime issuedAt =
                    readIssuedAt(replacementId);

            OffsetDateTime expiresAt =
                    readDeadline(replacementId);

            assertNotNull(issuedAt);

            assertNotNull(expiresAt);

            assertTrue(
                    expiresAt.isAfter(issuedAt)
            );

            assertEquals(
                    1L,
                    activeOfferCount()
            );

        } else {

            // Order B:
            // Issuance encounters the original
            // active offer and returns conflict.
            // Expiration subsequently succeeds.

            assertEquals(
                    1L,
                    successfulCount(results)
            );

            assertConflict(
                    issuance,
                    ACTIVE_OFFER_CONFLICT
            );

            assertEquals(
                    replacementBefore,
                    readSnapshot(replacementId)
            );

            assertEquals(
                    "DRAFT",
                    readStatus(replacementId)
            );

            assertEquals(
                    0L,
                    auditCount(
                            replacementId,
                            "ISSUED"
                    )
            );

            assertNull(
                    readIssuedAt(replacementId)
            );

            assertNull(
                    readDeadline(replacementId)
            );

            assertEquals(
                    0L,
                    activeOfferCount()
            );
        }

        assertEquals(
                "APPROVED",
                readApplicationStatus()
        );

        assertTrue(
                activeOfferCount() <= 1
        );

        printResults(
                "EXPIRATION VS REPLACEMENT ISSUANCE",
                results
        );
    }

    // ==========================================
    // TEST 5: CONCURRENT AUTHORIZATION
    // ==========================================

    @Test
    void onlyAuthorizedStaffCanExpireConcurrently()
            throws Exception {

        UUID offerId = createOverdueOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        List<OperationResult> results =
                executeConcurrentOperations(
                        Operation.EXPIRE,
                        staffId,
                        offerId,
                        Operation.EXPIRE,
                        borrowerId,
                        offerId
                );

        OperationResult authorized =
                results.get(0);

        OperationResult unauthorized =
                results.get(1);

        assertTrue(
                authorized.successful()
        );

        assertFalse(
                unauthorized.successful()
        );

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

        assertTerminalTransition(
                offerId,
                original,
                "EXPIRED",
                staffId
        );

        Long unauthorizedAudits =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND performed_by = ?
                          AND action = 'EXPIRED'
                        """,
                        Long.class,
                        offerId,
                        borrowerId
                );

        assertEquals(
                Long.valueOf(0),
                unauthorizedAudits
        );

        assertEquals(
                0L,
                activeOfferCount()
        );

        printResults(
                "CONCURRENT EXPIRATION AUTHORIZATION",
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
                    UUID firstOfferId,
                    Operation secondOperation,
                    UUID secondActor,
                    UUID secondOfferId)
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
                                    firstOfferId,
                                    ready,
                                    start
                            )
                    );

            Future<OperationResult> secondFuture =
                    executor.submit(
                            () -> attemptOperation(
                                    secondOperation,
                                    secondActor,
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

            return List.of(
                    first,
                    second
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

    private OperationResult attemptOperation(
            Operation operation,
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

            LoanOffer result =
                    switch (operation) {

                        case EXPIRE ->
                                offerService.expireOffer(
                                        actorId,
                                        offerId
                                );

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

            String expectedStatus =
                    switch (operation) {

                        case EXPIRE -> "EXPIRED";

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
                    offerId,
                    true,
                    HttpStatus.OK.value(),
                    "SUCCESS"
            );

        } catch (ResponseStatusException exception) {

            return new OperationResult(
                    operation,
                    actorId,
                    offerId,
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

        assertFalse(
                result.successful()
        );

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
    // TERMINAL TRANSITION VERIFICATION
    // ==========================================

    private void assertTerminalTransition(
            UUID offerId,
            OfferSnapshot original,
            String expectedStatus,
            UUID expectedActor) {

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                "ISSUED",
                original.status()
        );

        assertEquals(
                expectedStatus,
                current.status()
        );

        // Preserve every contractual field,
        // including immutable validity timestamps.

        assertEquals(
                original.contract(),
                current.contract()
        );

        assertEquals(
                TENURE,
                original.schedule().size()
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
                "APPROVED",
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
                auditCount(
                        offerId,
                        expectedStatus
                )
        );

        assertEquals(
                expectedActor,
                auditActor(
                        offerId,
                        expectedStatus
                )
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
                0L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        if ("EXPIRED".equals(expectedStatus)) {

            assertEquals(
                    0L,
                    auditCount(
                            offerId,
                            "WITHDRAWN"
                    )
            );

        } else {

            assertEquals(
                    0L,
                    auditCount(
                            offerId,
                            "EXPIRED"
                    )
            );
        }
    }

    // ==========================================
    // FINANCIAL TERMS PRESERVATION
    // ==========================================

    private void assertFinancialTermsPreserved(
            Map<String, Object> original,
            Map<String, Object> current) {

        List<String> immutableFields = List.of(
                "id",
                "application_id",
                "version",
                "principal_amount",
                "annual_interest_rate",
                "tenure_months",
                "total_interest",
                "total_repayment",
                "created_at"
        );

        for (String field : immutableFields) {

            assertEquals(
                    original.get(field),
                    current.get(field),
                    "Contract field changed: " + field
            );
        }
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

        // Establish historical creation time
        // before constructing immutable schedules.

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
                staffId,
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
                staffId,
                "ISSUED",
                issuedAt
        );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertNotNull(
                readIssuedAt(offerId)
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
                0L,
                auditCount(
                        offerId,
                        "EXPIRED"
                )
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
                "expiration-concurrency-"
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
                "Expiration concurrency verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    // ==========================================
    // COMPLETE DATABASE SNAPSHOT
    // ==========================================

    private OfferSnapshot readSnapshot(
            UUID offerId) {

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
    // AUDIT VERIFICATION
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
    // DATABASE CLOCK AND VALIDITY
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

    private OffsetDateTime readIssuedAt(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT issued_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> rs.getObject(
                        "issued_at",
                        OffsetDateTime.class
                ),
                offerId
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

    // ==========================================
    // CONCURRENCY TEST REPORTING
    // ==========================================

    private void printResults(
            String scenario,
            List<OperationResult> results) {

        System.out.println();

        System.out.println(
                "=== " + scenario + " ==="
        );

        for (OperationResult result : results) {

            System.out.println(
                    "Operation: "
                            + result.operation()
            );

            System.out.println(
                    "Offer: "
                            + result.offerId()
            );

            System.out.println(
                    "Actor: "
                            + result.actorId()
            );

            System.out.println(
                    "Status code: "
                            + result.statusCode()
            );

            System.out.println(
                    "Result: "
                            + result.message()
            );

            System.out.println(
                    "Final committed status: "
                            + readStatus(
                                    result.offerId()
                            )
            );
        }

        System.out.println(
                "Successful operations: "
                        + successfulCount(results)
        );

        System.out.println(
                "Active offers: "
                        + activeOfferCount()
        );

        System.out.println(
                "Financial integrity: VERIFIED"
        );

        System.out.println(
                "===================================="
        );
    }

    /*
     * Committed synthetic fixtures are retained
     * because repayment schedules and audit
     * records are immutable.
     *
     * TODO: Disposable test database isolation.
     */
}
