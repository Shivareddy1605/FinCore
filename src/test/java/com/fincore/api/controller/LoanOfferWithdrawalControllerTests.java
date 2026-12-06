
package com.fincore.api.controller;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferService;
import com.fincore.api.service.LoanCalculationService;
import com.fincore.api.service.LoanOfferScheduleBackfillService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOfferWithdrawalControllerTests {

    @Autowired
    private MockMvc mockMvc;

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
    private UUID adminId;
    private UUID operationsId;
    private UUID disabledStaffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String WITHDRAW_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/withdraw";

    private static final String STAFF_LIST_ENDPOINT =
            "/api/operations/loan-applications/{applicationId}/offers";

    private static final String BORROWER_LIST_ENDPOINT =
            "/api/loan-applications/{applicationId}/offers";

    private static final String BORROWER_DETAIL_ENDPOINT =
            "/api/loan-offers/{offerId}";

    private static final String BORROWER_SCHEDULE_ENDPOINT =
            "/api/loan-offers/{offerId}/schedule";

    private static final String ACCEPT_ENDPOINT =
            "/api/loan-offers/{offerId}/accept";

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

        disabledStaffId =
                createUser("OPERATIONS", "DISABLED");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: OPERATIONS WITHDRAWS DRAFT
    // ==========================================

    @Test
    void operationsCanWithdrawDraftOffer()
            throws Exception {

        UUID offerId = createDraft();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertNull(readValidity(offerId).issuedAt());

        assertNull(readValidity(offerId).expiresAt());

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 2: OPERATIONS WITHDRAWS ISSUED OFFER
    // ==========================================

    @Test
    void operationsCanWithdrawIssuedOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );
    }

    // ==========================================
    // TEST 3: ADMIN WITHDRAWS DRAFT
    // ==========================================

    @Test
    void adminCanWithdrawDraftOffer()
            throws Exception {

        UUID offerId = createDraft();

        assertSuccessfulWithdrawal(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 4: ADMIN WITHDRAWS ISSUED OFFER
    // ==========================================

    @Test
    void adminCanWithdrawIssuedOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                adminId,
                offerId
        );
    }

    // ==========================================
    // TEST 5: BORROWER AUTHORIZATION
    // ==========================================

    @Test
    void borrowerCannotWithdrawOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                borrowerId,
                offerId,
                403
        );
    }

    // ==========================================
    // TEST 6: DISABLED STAFF
    // ==========================================

    @Test
    void disabledStaffCannotWithdrawOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                disabledStaffId,
                offerId,
                403
        );
    }

    // ==========================================
    // TEST 7: UNKNOWN ACCOUNT
    // ==========================================

    @Test
    void unknownStaffCannotWithdrawOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                UUID.randomUUID(),
                offerId,
                403
        );
    }

    // ==========================================
    // TEST 8: UNAUTHENTICATED WITHDRAWAL
    // ==========================================

    @Test
    void unauthenticatedWithdrawalIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                null,
                offerId,
                401
        );
    }

    // ==========================================
    // TEST 9: UNKNOWN OFFER
    // ==========================================

    @Test
    void unknownOfferReturnsNotFound()
            throws Exception {

        mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        UUID.randomUUID()
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isNotFound());

        assertEquals(
                0L,
                applicationOfferCount()
        );
    }

    // ==========================================
    // TEST 10: INVALID OFFER UUID
    // ==========================================

    @Test
    void invalidOfferUuidReturnsBadRequest()
            throws Exception {

        mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        "invalid-offer-id"
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isBadRequest());

        assertEquals(
                0L,
                applicationOfferCount()
        );
    }

    // ==========================================
    // TEST 11: ACCEPTED OFFER IS TERMINAL
    // ==========================================

    @Test
    void acceptedOfferCannotBeWithdrawn()
            throws Exception {

        UUID offerId = createIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertRejectedWithdrawal(
                operationsId,
                offerId,
                409
        );

        assertEquals(
                "ACCEPTED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );
    }

    // ==========================================
    // TEST 12: EXPIRED OFFER IS TERMINAL
    // V23-COMPATIBLE FIXTURE
    // ==========================================

    @Test
    void expiredOfferCannotBeWithdrawn()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        LoanOffer expired =
                offerService.expireOffer(
                        operationsId,
                        offerId
                );

        assertEquals(
                offerId,
                expired.getId()
        );

        assertEquals(
                "EXPIRED",
                expired.getStatus()
        );

        assertEquals(
                "EXPIRED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                operationsId,
                auditActor(offerId, "EXPIRED")
        );

        assertRejectedWithdrawal(
                adminId,
                offerId,
                409
        );

        assertEquals(
                "EXPIRED",
                readStatus(offerId)
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                0L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 13: REPEATED WITHDRAWAL
    // ==========================================

    @Test
    void repeatedWithdrawalReturnsConflict()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        assertRejectedWithdrawal(
                adminId,
                offerId,
                409
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                operationsId,
                auditActor(offerId, "WITHDRAWN")
        );
    }

    // ==========================================
    // TEST 14: STAFF CAN SEE WITHDRAWN OFFER
    // ==========================================

    @Test
    void withdrawnOfferRemainsVisibleToStaff()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        mockMvc.perform(
                get(
                        STAFF_LIST_ENDPOINT,
                        applicationId
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(
                jsonPath("$[0].id")
                        .value(offerId.toString())
        )
        .andExpect(
                jsonPath("$[0].status")
                        .value("WITHDRAWN")
        );
    }

    // ==========================================
    // TEST 15: BORROWER LIST HIDES WITHDRAWN OFFER
    // ==========================================

    @Test
    void withdrawnOfferIsHiddenFromBorrowerList()
            throws Exception {

        UUID offerId = createIssuedOffer();

        mockMvc.perform(
                get(
                        BORROWER_LIST_ENDPOINT,
                        applicationId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isOk())
        .andExpect(
                jsonPath("$.length()").value(1)
        );

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        mockMvc.perform(
                get(
                        BORROWER_LIST_ENDPOINT,
                        applicationId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isOk())
        .andExpect(
                jsonPath("$.length()").value(0)
        );
    }

    // ==========================================
    // TEST 16: BORROWER DETAIL IS HIDDEN
    // ==========================================

    @Test
    void withdrawnOfferDetailReturnsNotFound()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        mockMvc.perform(
                get(
                        BORROWER_DETAIL_ENDPOINT,
                        offerId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isNotFound());

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );
    }

    // ==========================================
    // TEST 17: BORROWER SCHEDULE IS HIDDEN
    // ==========================================

    @Test
    void withdrawnOfferScheduleReturnsNotFound()
            throws Exception {

        UUID offerId = createIssuedOffer();

        List<Map<String, Object>> originalSchedule =
                readSchedule(offerId);

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        mockMvc.perform(
                get(
                        BORROWER_SCHEDULE_ENDPOINT,
                        offerId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isNotFound());

        assertEquals(
                originalSchedule,
                readSchedule(offerId)
        );

        assertEquals(
                TENURE,
                originalSchedule.size()
        );
    }

    // ==========================================
    // TEST 18: WITHDRAWN OFFER CANNOT BE ACCEPTED
    // ==========================================

    @Test
    void withdrawnOfferCannotBeAcceptedThroughApi()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertSuccessfulWithdrawal(
                operationsId,
                offerId
        );

        mockMvc.perform(
                post(
                        ACCEPT_ENDPOINT,
                        offerId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isConflict());

        assertEquals(
                "WITHDRAWN",
                readStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );
    }

    // ==========================================
    // TEST 19: JWT ROLE CLAIM CANNOT OVERRIDE DB
    // ==========================================

    @Test
    void borrowerWithAdminClaimCannotWithdraw()
            throws Exception {

        UUID offerId = createIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        offerId
                )
                .with(
                        jwt().jwt(token ->
                                token.subject(
                                        borrowerId.toString()
                                )
                                .claim("role", "ADMIN")
                        )
                )
        )
        .andExpect(status().isForbidden());

        assertEquals(
                original,
                readSnapshot(offerId)
        );
    }

    // ==========================================
    // SUCCESSFUL WITHDRAWAL VERIFICATION
    // ==========================================

    private void assertSuccessfulWithdrawal(
            UUID actorId,
            UUID offerId)
            throws Exception {

        OfferSnapshot original =
                readSnapshot(offerId);

        assertEquals(
                TENURE,
                original.schedule().size()
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        ResultActions response = mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        offerId
                )
                .with(authenticate(actorId))
        )
        .andExpect(status().isOk())
        .andExpect(
                jsonPath("$.id")
                        .value(offerId.toString())
        )
        .andExpect(
                jsonPath("$.applicationId")
                        .value(applicationId.toString())
        )
        .andExpect(
                jsonPath("$.status")
                        .value("WITHDRAWN")
        )
        .andExpect(
                jsonPath("$.version").value(1)
        )
        .andExpect(
                jsonPath("$.principalAmount")
                        .value(100000.00)
        )
        .andExpect(
                jsonPath("$.annualInterestRate")
                        .value(12.0)
        )
        .andExpect(
                jsonPath("$.tenureMonths")
                        .value(TENURE)
        )
        .andExpect(
                jsonPath("$.totalInterest")
                        .value(6618.53)
        )
        .andExpect(
                jsonPath("$.totalRepayment")
                        .value(106618.53)
        )
        .andExpect(
                jsonPath("$.createdAt").isNotEmpty()
        );

        ValiditySnapshot validity =
                original.validity();

        if (validity.issuedAt() == null) {

            response.andExpect(
                    jsonPath("$.issuedAt")
                            .doesNotExist()
            );

            response.andExpect(
                    jsonPath("$.expiresAt")
                            .doesNotExist()
            );

        } else {

            response.andExpect(
                    jsonPath("$.issuedAt").isNotEmpty()
            );

            response.andExpect(
                    jsonPath("$.expiresAt").isNotEmpty()
            );

            response.andExpect(result -> {

                String body = result.getResponse()
                        .getContentAsString();

                String issuedAt =
                        com.jayway.jsonpath.JsonPath
                                .read(body, "$.issuedAt");

                String expiresAt =
                        com.jayway.jsonpath.JsonPath
                                .read(body, "$.expiresAt");

                assertEquals(
                        validity.issuedAt().toInstant(),
                        OffsetDateTime.parse(issuedAt)
                                .toInstant()
                );

                assertEquals(
                        validity.expiresAt().toInstant(),
                        OffsetDateTime.parse(expiresAt)
                                .toInstant()
                );
            });
        }

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                "WITHDRAWN",
                current.status()
        );

        assertEquals(
                original.contract(),
                current.contract()
        );

        assertEquals(
                original.validity(),
                current.validity()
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
                original.audits().size() + 1,
                current.audits().size()
        );

        assertTrue(
                current.audits()
                        .containsAll(original.audits())
        );

        assertEquals(
                1L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(
                actorId,
                auditActor(offerId, "WITHDRAWN")
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                0L,
                activeOfferCount()
        );
    }

    // ==========================================
    // REJECTED WITHDRAWAL VERIFICATION
    // ==========================================

    private void assertRejectedWithdrawal(
            UUID actorId,
            UUID offerId,
            int expectedStatus)
            throws Exception {

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalActiveOffers =
                activeOfferCount();

        if (actorId == null) {

            mockMvc.perform(
                    post(
                            WITHDRAW_ENDPOINT,
                            offerId
                    )
            )
            .andExpect(
                    status().is(expectedStatus)
            );

        } else {

            mockMvc.perform(
                    post(
                            WITHDRAW_ENDPOINT,
                            offerId
                    )
                    .with(authenticate(actorId))
            )
            .andExpect(
                    status().is(expectedStatus)
            );
        }

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                originalActiveOffers,
                activeOfferCount()
        );
    }

    // ==========================================
    // COMPLETE OFFER SNAPSHOT
    // ==========================================

    private record ValiditySnapshot(
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private record OfferSnapshot(
            String status,
            Map<String, Object> contract,
            ValiditySnapshot validity,
            List<Map<String, Object>> schedule,
            List<Map<String, Object>> audits,
            String applicationStatus) {
    }

    private OfferSnapshot readSnapshot(
            UUID offerId) {

        return new OfferSnapshot(
                readStatus(offerId),
                readContract(offerId),
                readValidity(offerId),
                readSchedule(offerId),
                readAudits(offerId),
                readApplicationStatus()
        );
    }

    // ==========================================
    // OVERDUE OFFER FIXTURE
    // ==========================================

    private UUID createOverdueIssuedOffer() {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime now = databaseTime();

        OffsetDateTime createdAt =
                now.minusDays(10);

        OffsetDateTime issuedAt =
                now.minusDays(9);

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        // Establish historical creation time
        // before generating the immutable schedule.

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
                operationsId,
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
                operationsId,
                "ISSUED",
                issuedAt
        );

        ValiditySnapshot validity =
                readValidity(offerId);

        assertNotNull(validity.issuedAt());

        assertNotNull(validity.expiresAt());

        assertFalse(
                databaseTime().isBefore(
                        validity.expiresAt()
                ),
                "Expiration fixture must be overdue"
        );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertEquals(
                TENURE,
                readSchedule(offerId).size()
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

        assertEquals(1L, activeOfferCount());

        return offerId;
    }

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

    private OffsetDateTime databaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) ->
                        rs.getObject(
                                1,
                                OffsetDateTime.class
                        )
        );
    }

    // ==========================================
    // DATABASE ASSERTIONS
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

    private long applicationOfferCount() {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offers
                WHERE application_id = ?
                """,
                Long.class,
                applicationId
        );

        assertNotNull(count);

        return count;
    }

    private long activeOfferCount() {

        Long count = jdbcTemplate.queryForObject(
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
    // JWT AUTHENTICATION HELPER
    // ==========================================

    private RequestPostProcessor authenticate(
            UUID userId) {

        return jwt().jwt(token ->
                token.subject(userId.toString())
        );
    }

    // ==========================================
    // OFFER FIXTURES
    // ==========================================

    private UUID createDraft() {

        LoanOffer draft =
                offerService.createDraft(
                        operationsId,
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
                        operationsId,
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

    private UUID createUser(
            String role,
            String status) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "withdrawal-api-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash(
                "test-password-hash"
        );

        user.setRole(role);

        user.setStatus(status);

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
                "Withdrawal REST API verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }
}
