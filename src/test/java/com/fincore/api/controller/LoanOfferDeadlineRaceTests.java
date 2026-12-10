
package com.fincore.api.controller;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanCalculationService;
import com.fincore.api.service.LoanOfferScheduleBackfillService;
import com.fincore.api.service.LoanOfferValidityPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;

import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.post;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.status;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.content;

@SpringBootTest
@AutoConfigureMockMvc
class LoanOfferDeadlineRaceTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @MockitoSpyBean
    private LoanOfferValidityPolicy validityPolicy;

    private UUID borrowerId;
    private UUID staffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String DEADLINE_ERROR =
            "Loan offer acceptance deadline has expired";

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
    // TEST 1: NORMAL ACCEPTANCE BEFORE DEADLINE
    // ==========================================

    @Test
    void validOfferAcceptanceReturnsSuccess()
            throws Exception {

        UUID offerId = createIssuedOffer(false);

        OfferSnapshot original =
                readOffer(offerId);

        ScheduleSnapshot originalSchedule =
                readSchedule(offerId);

        mockMvc.perform(
                post(
                        "/api/loan-offers/{offerId}/accept",
                        offerId
                )
                .with(
                        jwt().jwt(token ->
                                token.subject(
                                        borrowerId.toString()
                                )
                                .claim("role", "BORROWER")
                        )
                )
        )
        .andExpect(status().isOk());

        OfferSnapshot current =
                readOffer(offerId);

        assertEquals(
                "ACCEPTED",
                current.status()
        );

        assertContractPreserved(
                original,
                current
        );

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                1L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertEquals(
                borrowerId,
                acceptanceAuditActor(offerId)
        );

        assertApplicationApproved();
    }

    // ==========================================
    // TEST 2: SERVICE REJECTS EXPIRED OFFER
    // ==========================================

    @Test
    void expiredOfferAcceptanceReturnsConflict()
            throws Exception {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        ScheduleSnapshot originalSchedule =
                readSchedule(offerId);

        mockMvc.perform(
                post(
                        "/api/loan-offers/{offerId}/accept",
                        offerId
                )
                .with(
                        jwt().jwt(token ->
                                token.subject(
                                        borrowerId.toString()
                                )
                                .claim("role", "BORROWER")
                        )
                )
        )
        .andExpect(status().isConflict());

        assertRejectedAcceptancePreserved(
                offerId,
                original,
                originalSchedule
        );
    }

    // ==========================================
    // TEST 3: DATABASE CATCHES MISSED DEADLINE
    // ==========================================

    @Test
    void databaseDeadlineViolationReturnsConflict()
            throws Exception {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        ScheduleSnapshot originalSchedule =
                readSchedule(offerId);

        simulatePreviouslyValidDeadline(original);

        mockMvc.perform(
                post(
                        "/api/loan-offers/{offerId}/accept",
                        offerId
                )
                .with(
                        jwt().jwt(token ->
                                token.subject(
                                        borrowerId.toString()
                                )
                                .claim("role", "BORROWER")
                        )
                )
        )
        .andExpect(status().isConflict())
        .andExpect(
                content().string(DEADLINE_ERROR)
        );

        verify(validityPolicy).isExpired(
                eq(original.expiresAt()),
                any(OffsetDateTime.class)
        );

        assertRejectedAcceptancePreserved(
                offerId,
                original,
                originalSchedule
        );
    }

    // ==========================================
    // TEST 4: DATABASE REJECTION ROLLS BACK
    // ==========================================

    @Test
    void databaseDeadlineRejectionPreservesCommittedState()
            throws Exception {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        ScheduleSnapshot originalSchedule =
                readSchedule(offerId);

        simulatePreviouslyValidDeadline(original);

        mockMvc.perform(
                post(
                        "/api/loan-offers/{offerId}/accept",
                        offerId
                )
                .with(
                        jwt().jwt(token ->
                                token.subject(
                                        borrowerId.toString()
                                )
                                .claim("role", "BORROWER")
                        )
                )
        )
        .andExpect(status().isConflict())
        .andExpect(
                content().string(DEADLINE_ERROR)
        );

        // No outer test transaction is active.
        // These queries independently inspect
        // committed database state after rejection.

        assertEquals(
                original,
                readOffer(offerId)
        );

        assertEquals(
                "ISSUED",
                readOffer(offerId).status()
        );

        assertEquals(
                0L,
                auditCount(
                        offerId,
                        "ACCEPTED"
                )
        );

        assertRejectedAcceptancePreserved(
                offerId,
                original,
                originalSchedule
        );
    }

    // ==========================================
    // TEST 5: REPEATED DATABASE REJECTION
    // ==========================================

    @Test
    void repeatedDatabaseDeadlineRejectionIsSafe()
            throws Exception {

        UUID offerId = createIssuedOffer(true);

        OfferSnapshot original =
                readOffer(offerId);

        ScheduleSnapshot originalSchedule =
                readSchedule(offerId);

        simulatePreviouslyValidDeadline(original);

        for (int attempt = 0; attempt < 2; attempt++) {

            mockMvc.perform(
                    post(
                            "/api/loan-offers/{offerId}/accept",
                            offerId
                    )
                    .with(
                            jwt().jwt(token ->
                                    token.subject(
                                            borrowerId.toString()
                                    )
                                    .claim(
                                            "role",
                                            "BORROWER"
                                    )
                            )
                    )
            )
            .andExpect(status().isConflict())
            .andExpect(
                    content().string(DEADLINE_ERROR)
            );

            assertRejectedAcceptancePreserved(
                    offerId,
                    original,
                    originalSchedule
            );
        }
    }

    // ==========================================
    // SIMULATE SERVICE-TO-DATABASE TIMING GAP
    // ==========================================

    private void simulatePreviouslyValidDeadline(
            OfferSnapshot snapshot) {

        assertNotNull(snapshot.expiresAt());

        assertFalse(
                databaseTime().isBefore(
                        snapshot.expiresAt()
                )
        );

        // Simulate the service having observed
        // an unexpired offer immediately before
        // the actual deadline passed.
        //
        // PostgreSQL remains completely unmocked.

        doReturn(false)
                .when(validityPolicy)
                .isExpired(
                        eq(snapshot.expiresAt()),
                        any(OffsetDateTime.class)
                );
    }

    // ==========================================
    // COMMITTED HISTORICAL OFFER FIXTURE
    // ==========================================

    private UUID createIssuedOffer(boolean expired) {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime currentTime =
                databaseTime();

        OffsetDateTime createdAt = expired
                ? currentTime.minusDays(10)
                : currentTime.minusHours(1);

        OffsetDateTime issuedAt = expired
                ? currentTime.minusDays(9)
                : currentTime;

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        // Create the historical draft before
        // generating its repayment schedule.

        int inserted = jdbcTemplate.update(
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
        );

        assertEquals(1, inserted);

        assertEquals(
                TENURE,
                backfillService.backfillOffer(
                        offerId
                )
        );

        insertAudit(
                offerId,
                staffId,
                "DRAFT_CREATED",
                createdAt
        );

        int updated = jdbcTemplate.update(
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
        );

        assertEquals(1, updated);

        insertAudit(
                offerId,
                staffId,
                "ISSUED",
                issuedAt
        );

        OfferSnapshot snapshot =
                readOffer(offerId);

        assertEquals(
                "ISSUED",
                snapshot.status()
        );

        assertEquals(
                expired,
                !databaseTime().isBefore(
                        snapshot.expiresAt()
                )
        );

        assertEquals(
                (long) TENURE,
                readSchedule(offerId).installments()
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

        return offerId;
    }

    // ==========================================
    // REJECTED ACCEPTANCE VERIFICATION
    // ==========================================

    private void assertRejectedAcceptancePreserved(
            UUID offerId,
            OfferSnapshot original,
            ScheduleSnapshot originalSchedule) {

        assertEquals(
                original,
                readOffer(offerId)
        );

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                "ISSUED",
                readOffer(offerId).status()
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

        assertApplicationApproved();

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
    }

    // ==========================================
    // OFFER SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            BigDecimal principal,
            BigDecimal annualRate,
            int tenure,
            BigDecimal totalInterest,
            BigDecimal totalRepayment,
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private OfferSnapshot readOffer(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT status,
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
                (rs, rowNum) -> new OfferSnapshot(
                        rs.getString("status"),
                        rs.getBigDecimal(
                                "principal_amount"),
                        rs.getBigDecimal(
                                "annual_interest_rate"),
                        rs.getInt("tenure_months"),
                        rs.getBigDecimal(
                                "total_interest"),
                        rs.getBigDecimal(
                                "total_repayment"),
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class),
                        rs.getObject(
                                "issued_at",
                                OffsetDateTime.class),
                        rs.getObject(
                                "expires_at",
                                OffsetDateTime.class)
                ),
                offerId
        );
    }

    private void assertContractPreserved(
            OfferSnapshot original,
            OfferSnapshot current) {

        assertEquals(
                new OfferSnapshot(
                        current.status(),
                        original.principal(),
                        original.annualRate(),
                        original.tenure(),
                        original.totalInterest(),
                        original.totalRepayment(),
                        original.createdAt(),
                        original.issuedAt(),
                        original.expiresAt()
                ),
                current
        );
    }

    // ==========================================
    // REPAYMENT SCHEDULE SNAPSHOT
    // ==========================================

    private record ScheduleSnapshot(
            long installments,
            BigDecimal principal,
            BigDecimal interest,
            BigDecimal repayment) {
    }

    private ScheduleSnapshot readSchedule(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT
                    COUNT(*) AS installments,
                    SUM(principal_amount) AS principal,
                    SUM(interest_amount) AS interest,
                    SUM(installment_amount) AS repayment
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                (rs, rowNum) -> new ScheduleSnapshot(
                        rs.getLong("installments"),
                        rs.getBigDecimal("principal"),
                        rs.getBigDecimal("interest"),
                        rs.getBigDecimal("repayment")
                ),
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

        int inserted = jdbcTemplate.update(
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
        );

        assertEquals(1, inserted);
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

    private UUID acceptanceAuditActor(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'ACCEPTED'
                """,
                UUID.class,
                offerId
        );
    }

    // ==========================================
    // DATABASE CLOCK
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

    // ==========================================
    // APPLICATION VERIFICATION
    // ==========================================

    private void assertApplicationApproved() {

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
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "deadline-race-"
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

    private UUID createApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Deadline race integration verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }


// ==========================================
// V23 EXPIRATION DEADLINE PROTECTION
// ==========================================

private static final String EXPIRATION_ENDPOINT =
        "/api/operations/loan-offers/{offerId}/expire";

private static final String EXPIRATION_DEADLINE_ERROR =
        "Loan offer expiration deadline has not been reached";


// ==========================================
// TEST 6: NORMAL OVERDUE EXPIRATION
// ==========================================

@Test
void validOverdueExpirationReturnsSuccess()
        throws Exception {

    UUID offerId = createIssuedOffer(true);

    OfferSnapshot original = readOffer(offerId);

    var originalSchedule =
            readExpirationSchedule(offerId);

    var originalAudits =
            readExpirationAudits(offerId);

    assertEquals(
            "ISSUED",
            original.status()
    );

    assertEquals(
            TENURE,
            originalSchedule.size()
    );

    assertFalse(
            databaseTime().isBefore(
                    original.expiresAt()
            )
    );

    performExpirationRequest(offerId)
            .andExpect(status().isOk());

    OfferSnapshot current = readOffer(offerId);

    assertEquals(
            "EXPIRED",
            current.status()
    );

    assertContractPreserved(
            original,
            current
    );

    assertEquals(
            originalSchedule,
            readExpirationSchedule(offerId)
    );

    var currentAudits =
            readExpirationAudits(offerId);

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
            1L,
            auditCount(offerId, "EXPIRED")
    );

    assertEquals(
            staffId,
            expirationAuditActor(offerId)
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
            expirationActiveOfferCount()
    );

    assertApplicationApproved();
}


// ==========================================
// TEST 7: NORMAL SERVICE DEADLINE REJECTION
// ==========================================

@Test
void prematureExpirationReturnsConflict()
        throws Exception {

    UUID offerId = createIssuedOffer(false);

    ExpirationState original =
            readExpirationState(offerId);

    assertTrue(
            databaseTime().isBefore(
                    original.offer().expiresAt()
            )
    );

    performExpirationRequest(offerId)
            .andExpect(status().isConflict());

    assertRejectedExpirationPreserved(
            offerId,
            original
    );
}


// ==========================================
// TEST 8: DATABASE CATCHES INCORRECT
//         JAVA EXPIRATION DECISION
// ==========================================

@Test
void databaseExpirationViolationReturnsConflict()
        throws Exception {

    UUID offerId = createIssuedOffer(false);

    ExpirationState original =
            readExpirationState(offerId);

    simulateIncorrectExpirationDecision(
            original.offer()
    );

    performExpirationRequest(offerId)
            .andExpect(status().isConflict())
            .andExpect(
                    content().string(
                            EXPIRATION_DEADLINE_ERROR
                    )
            );

    verify(validityPolicy).isExpired(
            eq(original.offer().expiresAt()),
            any(OffsetDateTime.class)
    );

    assertRejectedExpirationPreserved(
            offerId,
            original
    );
}


// ==========================================
// TEST 9: DATABASE REJECTION PRESERVES
//         COMMITTED FINANCIAL STATE
// ==========================================

@Test
void databaseExpirationRejectionPreservesCommittedState()
        throws Exception {

    UUID offerId = createIssuedOffer(false);

    ExpirationState original =
            readExpirationState(offerId);

    simulateIncorrectExpirationDecision(
            original.offer()
    );

    performExpirationRequest(offerId)
            .andExpect(status().isConflict())
            .andExpect(
                    content().string(
                            EXPIRATION_DEADLINE_ERROR
                    )
            );

    // No outer test transaction is active.
    // Read independently committed database state.

    assertRejectedExpirationPreserved(
            offerId,
            original
    );

    assertEquals(
            original.offer().createdAt(),
            readOffer(offerId).createdAt()
    );

    assertEquals(
            original.offer().issuedAt(),
            readOffer(offerId).issuedAt()
    );

    assertEquals(
            original.offer().expiresAt(),
            readOffer(offerId).expiresAt()
    );

    assertEquals(
            original.offer().totalRepayment(),
            readOffer(offerId).totalRepayment()
    );

    assertEquals(
            TENURE,
            readExpirationSchedule(offerId).size()
    );
}


// ==========================================
// TEST 10: REPEATED DATABASE REJECTION
// ==========================================

@Test
void repeatedDatabaseExpirationRejectionIsSafe()
        throws Exception {

    UUID offerId = createIssuedOffer(false);

    ExpirationState original =
            readExpirationState(offerId);

    simulateIncorrectExpirationDecision(
            original.offer()
    );

    for (int attempt = 0; attempt < 2; attempt++) {

        performExpirationRequest(offerId)
                .andExpect(status().isConflict())
                .andExpect(
                        content().string(
                                EXPIRATION_DEADLINE_ERROR
                        )
                );

        assertRejectedExpirationPreserved(
                offerId,
                original
        );
    }

    verify(
            validityPolicy,
            org.mockito.Mockito.times(2)
    ).isExpired(
            eq(original.offer().expiresAt()),
            any(OffsetDateTime.class)
    );
}


// ==========================================
// TEST 11: BORROWER CAN STILL ACCEPT
//          AFTER FAILED EXPIRATION
// ==========================================

@Test
void failedExpirationDoesNotPreventValidAcceptance()
        throws Exception {

    UUID offerId = createIssuedOffer(false);

    ExpirationState original =
            readExpirationState(offerId);

    simulateIncorrectExpirationDecision(
            original.offer()
    );

    performExpirationRequest(offerId)
            .andExpect(status().isConflict())
            .andExpect(
                    content().string(
                            EXPIRATION_DEADLINE_ERROR
                    )
            );

    assertRejectedExpirationPreserved(
            offerId,
            original
    );

    // Restore the genuine expiration policy.

    org.mockito.Mockito.doCallRealMethod()
            .when(validityPolicy)
            .isExpired(
                    eq(original.offer().expiresAt()),
                    any(OffsetDateTime.class)
            );

    mockMvc.perform(
            post(
                    "/api/loan-offers/{offerId}/accept",
                    offerId
            )
            .with(
                    jwt().jwt(token ->
                            token.subject(
                                    borrowerId.toString()
                            )
                            .claim("role", "BORROWER")
                    )
            )
    )
    .andExpect(status().isOk());

    OfferSnapshot current =
            readOffer(offerId);

    assertEquals(
            "ACCEPTED",
            current.status()
    );

    assertContractPreserved(
            original.offer(),
            current
    );

    assertEquals(
            original.schedule(),
            readExpirationSchedule(offerId)
    );

    var currentAudits =
            readExpirationAudits(offerId);

    assertEquals(
            original.audits().size() + 1,
            currentAudits.size()
    );

    assertTrue(
            currentAudits.containsAll(
                    original.audits()
            )
    );

    assertEquals(
            1L,
            auditCount(offerId, "ACCEPTED")
    );

    assertEquals(
            borrowerId,
            acceptanceAuditActor(offerId)
    );

    assertEquals(
            0L,
            auditCount(offerId, "EXPIRED")
    );

    assertEquals(
            0L,
            auditCount(offerId, "WITHDRAWN")
    );

    assertEquals(
            1L,
            expirationActiveOfferCount()
    );

    assertApplicationApproved();
}


// ==========================================
// SIMULATE INCORRECT JAVA DEADLINE DECISION
// ==========================================

private void simulateIncorrectExpirationDecision(
        OfferSnapshot snapshot) {

    assertNotNull(
            snapshot.expiresAt()
    );

    assertTrue(
            databaseTime().isBefore(
                    snapshot.expiresAt()
            ),
            "Offer must not be overdue"
    );

    // Simulate Java incorrectly classifying
    // an unexpired offer as overdue.
    //
    // PostgreSQL remains completely unmocked.

    doReturn(true)
            .when(validityPolicy)
            .isExpired(
                    eq(snapshot.expiresAt()),
                    any(OffsetDateTime.class)
            );
}


// ==========================================
// EXPIRATION HTTP REQUEST HELPER
// ==========================================

private org.springframework.test.web.servlet.ResultActions
        performExpirationRequest(UUID offerId)
        throws Exception {

    return mockMvc.perform(
            post(
                    EXPIRATION_ENDPOINT,
                    offerId
            )
            .with(
                    jwt().jwt(token ->
                            token.subject(
                                    staffId.toString()
                            )
                            .claim("role", "OPERATIONS")
                    )
            )
    );
}


// ==========================================
// COMPLETE EXPIRATION SNAPSHOT
// ==========================================

private record ExpirationState(
        OfferSnapshot offer,
        java.util.List<java.util.Map<String, Object>> schedule,
        java.util.List<java.util.Map<String, Object>> audits,
        long activeOffers,
        String applicationStatus) {
}

private ExpirationState readExpirationState(
        UUID offerId) {

    return new ExpirationState(
            readOffer(offerId),
            readExpirationSchedule(offerId),
            readExpirationAudits(offerId),
            expirationActiveOfferCount(),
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
}


// ==========================================
// REJECTED EXPIRATION STATE VERIFICATION
// ==========================================

private void assertRejectedExpirationPreserved(
        UUID offerId,
        ExpirationState original) {

    assertEquals(
            original,
            readExpirationState(offerId)
    );

    assertEquals(
            "ISSUED",
            readOffer(offerId).status()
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
            0L,
            auditCount(offerId, "ACCEPTED")
    );

    assertEquals(
            0L,
            auditCount(offerId, "WITHDRAWN")
    );

    assertEquals(
            TENURE,
            readExpirationSchedule(offerId).size()
    );

    assertEquals(
            1L,
            expirationActiveOfferCount()
    );

    assertApplicationApproved();
}


// ==========================================
// COMPLETE REPAYMENT SCHEDULE SNAPSHOT
// ==========================================

private java.util.List<java.util.Map<String, Object>>
        readExpirationSchedule(UUID offerId) {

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


// ==========================================
// COMPLETE AUDIT HISTORY SNAPSHOT
// ==========================================

private java.util.List<java.util.Map<String, Object>>
        readExpirationAudits(UUID offerId) {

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
// EXPIRATION AUDIT ACTOR
// ==========================================

private UUID expirationAuditActor(
        UUID offerId) {

    return jdbcTemplate.queryForObject(
            """
            SELECT performed_by
            FROM loan_offer_audit
            WHERE offer_id = ?
              AND action = 'EXPIRED'
            """,
            UUID.class,
            offerId
    );
}


// ==========================================
// ACTIVE OFFER COUNT
// ==========================================

private long expirationActiveOfferCount() {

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

}
