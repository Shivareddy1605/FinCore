
package com.fincore.api.controller;

import com.fincore.api.dto.LoanCalculationResult;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanCalculationService;
import com.fincore.api.service.LoanOfferScheduleBackfillService;
import com.fincore.api.service.LoanOfferService;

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
class LoanOfferExpirationControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    private UUID operationsId;
    private UUID adminId;
    private UUID borrowerId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String EXPIRE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/expire";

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

    private static final String WITHDRAW_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/withdraw";

    private static final String ISSUE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/issue";


    // ==========================================
    // TEST FIXTURE INITIALIZATION
    // ==========================================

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

        operationsId = createUser("OPERATIONS", "ACTIVE");

        adminId = createUser("ADMIN", "ACTIVE");

        applicationId = createApplication();
    }


    // ==========================================
    // TEST 1: OPERATIONS EXPIRATION
    // ==========================================

    @Test
    void operationsCanExpireOverdueOffer()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );
    }


    // ==========================================
    // TEST 2: ADMIN EXPIRATION
    // ==========================================

    @Test
    void adminCanExpireOverdueOffer()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                adminId,
                offerId
        );
    }


    // ==========================================
    // TEST 3: BORROWER REJECTION
    // ==========================================

    @Test
    void borrowerCannotExpireOffer()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertRejectedExpiration(
                borrowerId,
                offerId,
                403
        );
    }


    // ==========================================
    // TEST 4: DISABLED OPERATIONS
    // ==========================================

    @Test
    void disabledOperationsCannotExpireOffer()
            throws Exception {

        UUID disabledId =
                createUser("OPERATIONS", "DISABLED");

        UUID offerId = createOverdueIssuedOffer();

        assertRejectedExpiration(
                disabledId,
                offerId,
                403
        );
    }


    // ==========================================
    // TEST 5: DISABLED ADMIN
    // ==========================================

    @Test
    void disabledAdminCannotExpireOffer()
            throws Exception {

        UUID disabledId =
                createUser("ADMIN", "DISABLED");

        UUID offerId = createOverdueIssuedOffer();

        assertRejectedExpiration(
                disabledId,
                offerId,
                403
        );
    }


    // ==========================================
    // TEST 6: UNKNOWN STAFF ACCOUNT
    // ==========================================

    @Test
    void unknownStaffCannotExpireOffer()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertRejectedExpiration(
                UUID.randomUUID(),
                offerId,
                403
        );
    }


    // ==========================================
    // TEST 7: MISSING AUTHENTICATION
    // ==========================================

    @Test
    void unauthenticatedExpirationReturnsUnauthorized()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertRejectedExpiration(
                null,
                offerId,
                401
        );
    }


    // ==========================================
    // TEST 8: UNKNOWN OFFER
    // ==========================================

    @Test
    void unknownOfferReturnsNotFound()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalCount = applicationOfferCount();

        mockMvc.perform(
                post(
                        EXPIRE_ENDPOINT,
                        UUID.randomUUID()
                )
                .with(authenticate(operationsId))
        )
        .andExpect(status().isNotFound());

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                originalCount,
                applicationOfferCount()
        );
    }


    // ==========================================
    // TEST 9: INVALID OFFER UUID
    // ==========================================

    @Test
    void invalidOfferUuidReturnsBadRequest()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        EXPIRE_ENDPOINT,
                        "invalid-uuid"
                )
                .with(authenticate(operationsId))
        )
        .andExpect(status().isBadRequest());

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(1L, activeOfferCount());
    }


    // ==========================================
    // TEST 10: PREMATURE OPERATIONS EXPIRATION
    // ==========================================

    @Test
    void operationsCannotExpireOfferBeforeDeadline()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertTrue(
                databaseTime().isBefore(
                        readValidity(offerId).expiresAt()
                )
        );

        assertRejectedExpiration(
                operationsId,
                offerId,
                409
        );

        assertEquals("ISSUED", readStatus(offerId));

        assertEquals(1L, activeOfferCount());

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );
    }


    // ==========================================
    // TEST 11: PREMATURE ADMIN EXPIRATION
    // ==========================================

    @Test
    void adminCannotExpireOfferBeforeDeadline()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedExpiration(
                adminId,
                offerId,
                409
        );
    }


    // ==========================================
    // TEST 12: DRAFT OFFER REJECTION
    // ==========================================

    @Test
    void draftOfferCannotExpire()
            throws Exception {

        UUID offerId = createDraft();

        assertRejectedExpiration(
                operationsId,
                offerId,
                409
        );

        assertEquals("DRAFT", readStatus(offerId));

        assertEquals(0L, activeOfferCount());
    }


    // ==========================================
    // TEST 13: ACCEPTED OFFER REJECTION
    // ==========================================

    @Test
    void acceptedOfferCannotExpire()
            throws Exception {

        UUID offerId = createIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        assertRejectedExpiration(
                operationsId,
                offerId,
                409
        );

        assertEquals("ACCEPTED", readStatus(offerId));

        assertEquals(
                1L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );
    }


    // ==========================================
    // TEST 14: WITHDRAWN OFFER REJECTION
    // ==========================================

    @Test
    void withdrawnOfferCannotExpire()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        offerService.withdrawOffer(
                operationsId,
                offerId
        );

        assertRejectedExpiration(
                adminId,
                offerId,
                409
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
                auditCount(offerId, "EXPIRED")
        );
    }


    // ==========================================
    // TEST 15: REPEATED EXPIRATION
    // ==========================================

    @Test
    void repeatedExpirationReturnsConflict()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        assertRejectedExpiration(
                adminId,
                offerId,
                409
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                operationsId,
                auditActor(offerId, "EXPIRED")
        );
    }


    // ==========================================
    // TEST 16: STAFF VISIBILITY
    // ==========================================

    @Test
    void expiredOfferRemainsVisibleToStaff()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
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
                        .value("EXPIRED")
        );
    }


    // ==========================================
    // TEST 17: BORROWER LIST VISIBILITY
    // ==========================================

    @Test
    void expiredOfferIsHiddenFromBorrowerList()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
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
    // TEST 18: BORROWER DETAIL VISIBILITY
    // ==========================================

    @Test
    void expiredOfferDetailReturnsNotFound()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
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
    }


    // ==========================================
    // TEST 19: BORROWER SCHEDULE VISIBILITY
    // ==========================================

    @Test
    void expiredOfferScheduleReturnsNotFound()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        var originalSchedule = readSchedule(offerId);

        assertSuccessfulExpiration(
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
    }


    // ==========================================
    // TEST 20: EXPIRED OFFER CANNOT BE ACCEPTED
    // ==========================================

    @Test
    void expiredOfferCannotBeAcceptedThroughApi()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        ACCEPT_ENDPOINT,
                        offerId
                )
                .with(authenticate(borrowerId))
        )
        .andExpect(status().isConflict());

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );
    }


    // ==========================================
    // TEST 21: EXPIRED OFFER CANNOT BE WITHDRAWN
    // ==========================================

    @Test
    void expiredOfferCannotBeWithdrawnThroughApi()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        offerId
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isConflict());

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );
    }


    // ==========================================
    // TEST 22: EXPIRED OFFER CANNOT BE REISSUED
    // ==========================================

    @Test
    void expiredOfferCannotBeReissuedThroughApi()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                offerId
        );

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        ISSUE_ENDPOINT,
                        offerId
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isConflict());

        assertEquals(
                original,
                readSnapshot(offerId)
        );
    }


    // ==========================================
    // TEST 23: REPLACEMENT OFFER ISSUANCE
    // ==========================================

    @Test
    void replacementOfferCanBeIssuedAfterExpiration()
            throws Exception {

        UUID originalOfferId =
                createOverdueIssuedOffer();

        assertSuccessfulExpiration(
                operationsId,
                originalOfferId
        );

        assertEquals(0L, activeOfferCount());

        OfferSnapshot expiredSnapshot =
                readSnapshot(originalOfferId);

        LoanOffer replacement =
                offerService.createDraft(
                        adminId,
                        applicationId,
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        UUID replacementId = replacement.getId();

        assertNotEquals(
                originalOfferId,
                replacementId
        );

        mockMvc.perform(
                post(
                        ISSUE_ENDPOINT,
                        replacementId
                )
                .with(authenticate(adminId))
        )
        .andExpect(status().isOk())
        .andExpect(
                jsonPath("$.id")
                        .value(replacementId.toString())
        )
        .andExpect(
                jsonPath("$.version").value(2)
        )
        .andExpect(
                jsonPath("$.status").value("ISSUED")
        )
        .andExpect(
                jsonPath("$.issuedAt").isNotEmpty()
        )
        .andExpect(
                jsonPath("$.expiresAt").isNotEmpty()
        );

        assertEquals(
                expiredSnapshot,
                readSnapshot(originalOfferId)
        );

        assertEquals(
                "ISSUED",
                readStatus(replacementId)
        );

        assertEquals(
                TENURE,
                readSchedule(replacementId).size()
        );

        assertEquals(
                1L,
                auditCount(replacementId, "ISSUED")
        );

        assertEquals(
                adminId,
                auditActor(replacementId, "ISSUED")
        );

        assertEquals(2L, applicationOfferCount());

        assertEquals(1L, activeOfferCount());
    }


    // ==========================================
    // TEST 24: ROLE CLAIM CANNOT OVERRIDE DB
    // ==========================================

    @Test
    void borrowerWithAdminClaimCannotExpire()
            throws Exception {

        UUID offerId = createOverdueIssuedOffer();

        OfferSnapshot original =
                readSnapshot(offerId);

        mockMvc.perform(
                post(
                        EXPIRE_ENDPOINT,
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

        assertEquals(1L, activeOfferCount());

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );
    }


    // ==========================================
    // SUCCESSFUL EXPIRATION VERIFICATION
    // ==========================================

    private void assertSuccessfulExpiration(
            UUID actorId,
            UUID offerId)
            throws Exception {

        OfferSnapshot original =
                readSnapshot(offerId);

        assertEquals("ISSUED", original.status());

        assertEquals(
                TENURE,
                original.schedule().size()
        );

        assertNotNull(
                original.validity().issuedAt()
        );

        assertNotNull(
                original.validity().expiresAt()
        );

        assertFalse(
                databaseTime().isBefore(
                        original.validity().expiresAt()
                )
        );

        assertEquals(
                0L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(1L, activeOfferCount());

        ResultActions response = mockMvc.perform(
                post(
                        EXPIRE_ENDPOINT,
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
                jsonPath("$.status").value("EXPIRED")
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
        )
        .andExpect(
                jsonPath("$.issuedAt").isNotEmpty()
        )
        .andExpect(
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
                    original.validity()
                            .issuedAt().toInstant(),
                    OffsetDateTime.parse(issuedAt)
                            .toInstant()
            );

            assertEquals(
                    original.validity()
                            .expiresAt().toInstant(),
                    OffsetDateTime.parse(expiresAt)
                            .toInstant()
            );
        });

        OfferSnapshot current =
                readSnapshot(offerId);

        assertEquals(
                "EXPIRED",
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
                auditCount(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "EXPIRED")
        );

        assertEquals(
                actorId,
                auditActor(offerId, "EXPIRED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
        );

        assertEquals(0L, activeOfferCount());
    }


    // ==========================================
    // REJECTED EXPIRATION VERIFICATION
    // ==========================================

    private void assertRejectedExpiration(
            UUID actorId,
            UUID offerId,
            int expectedStatus)
            throws Exception {

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalActiveOffers =
                activeOfferCount();

        long originalOfferCount =
                applicationOfferCount();

        if (actorId == null) {

            mockMvc.perform(
                    post(
                            EXPIRE_ENDPOINT,
                            offerId
                    )
            )
            .andExpect(
                    status().is(expectedStatus)
            );

        } else {

            mockMvc.perform(
                    post(
                            EXPIRE_ENDPOINT,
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

        assertEquals(
                originalOfferCount,
                applicationOfferCount()
        );
    }


    // ==========================================
    // DATABASE SNAPSHOT RECORDS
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

    private OfferSnapshot readSnapshot(UUID offerId) {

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
                )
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


    // ==========================================
    // AUDIT FIXTURE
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


    // ==========================================
    // DATABASE CLOCK
    // ==========================================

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
    // DATABASE SNAPSHOT HELPERS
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
                  AND status IN ('ISSUED', 'ACCEPTED')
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
    // STANDARD OFFER FIXTURES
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
                "expiration-api-"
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
                "Expiration REST API verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }
}
