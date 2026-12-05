
package com.fincore.api.controller;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOfferOperationsControllerTests {

    @Autowired
    private MockMvc mockMvc;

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
    private UUID disabledStaffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String VALID_REQUEST = """
            {
                "principalAmount": 100000.00,
                "annualInterestRate": 12.0000,
                "tenureMonths": 12
            }
            """;

    private static final String APPLICATION_ENDPOINT =
            "/api/operations/loan-applications/{applicationId}/offers";

    private static final String ISSUE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/issue";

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

        operationsId =
                createUser("OPERATIONS", "ACTIVE");

        disabledStaffId =
                createUser("OPERATIONS", "DISABLED");

        applicationId =
                createApplication("APPROVED");
    }

    // ==========================================
    // TEST 1: ADMIN DRAFT CREATION
    // ==========================================

    @Test
    void adminCanCreateDraftOffer() throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.applicationId")
                        .value(applicationId.toString()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.principalAmount")
                        .value(100000.00))
                .andExpect(jsonPath("$.annualInterestRate")
                        .value(12.0))
                .andExpect(jsonPath("$.tenureMonths").value(12))
                .andExpect(jsonPath("$.totalInterest")
                        .value(6618.53))
                .andExpect(jsonPath("$.totalRepayment")
                        .value(106618.53))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        assertEquals(1L, countOffers(applicationId));

        UUID offerId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM loan_offers
                WHERE application_id = ?
                """,
                UUID.class,
                applicationId
        );

        assertEquals(
                12L,
                countInstallments(offerId)
        );

        assertEquals(
                1L,
                countAuditEvents(
                        offerId,
                        "DRAFT_CREATED"
                )
        );

        assertAuditActor(
                offerId,
                "DRAFT_CREATED",
                adminId
        );
    }

    // ==========================================
    // TEST 2: OPERATIONS DRAFT CREATION
    // ==========================================

    @Test
    void operationsCanCreateDraftOffer()
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(operationsId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"));

        assertEquals(
                1L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 3: UNAUTHENTICATED CREATION
    // ==========================================

    @Test
    void unauthenticatedDraftCreationIsRejected()
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isUnauthorized());

        assertEquals(
                0L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 4: BORROWER CANNOT CREATE OFFER
    // ==========================================

    @Test
    void borrowerCannotCreateDraftOffer()
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isForbidden());

        assertEquals(
                0L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 5: DISABLED STAFF
    // ==========================================

    @Test
    void disabledStaffCannotCreateOffer()
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(disabledStaffId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isForbidden());

        assertEquals(
                0L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 6: UNKNOWN APPLICATION
    // ==========================================

    @Test
    void unknownApplicationReturnsNotFound()
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // TEST 7: APPLICATION ELIGIBILITY
    // ==========================================

    @Test
    void rejectedApplicationCannotHaveDraftOffer()
            throws Exception {

        UUID rejectedApplicationId =
                createApplication("REJECTED");

        mockMvc.perform(
                post(
                        APPLICATION_ENDPOINT,
                        rejectedApplicationId
                )
                        .with(authenticate(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isConflict());

        assertEquals(
                0L,
                countOffers(rejectedApplicationId)
        );
    }

    // ==========================================
    // TESTS 8-17: REQUEST BODY VALIDATION
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {

            "{}",

            """
            {
                "principalAmount": 0,
                "annualInterestRate": 12,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": -10000,
                "annualInterestRate": 12,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": 100000,
                "annualInterestRate": -1,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": 100000,
                "annualInterestRate": 12,
                "tenureMonths": 0
            }
            """,

            """
            {
                "principalAmount": 100000,
                "annualInterestRate": 12,
                "tenureMonths": 121
            }
            """,

            """
            {
                "principalAmount": 100000.123,
                "annualInterestRate": 12,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": 100000,
                "annualInterestRate": 12.12345,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": null,
                "annualInterestRate": 12,
                "tenureMonths": 12
            }
            """,

            """
            {
                "principalAmount": 100000,
                "annualInterestRate": 12,
                "tenureMonths": null
            }
            """
    })
    void invalidRequestBodyIsRejected(String request)
            throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request)
        )
                .andExpect(status().isBadRequest());

        assertEquals(
                0L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 18: MALFORMED JSON
    // ==========================================

    @Test
    void malformedJsonIsRejected() throws Exception {

        mockMvc.perform(
                post(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json")
        )
                .andExpect(status().isBadRequest());

        assertEquals(
                0L,
                countOffers(applicationId)
        );
    }

    // ==========================================
    // TEST 19: STAFF OFFER LIST
    // ==========================================

    @Test
    void staffCanRetrieveAllOfferVersions()
            throws Exception {

        LoanOffer first = createDraft();

        LoanOffer second = createDraft();

        offerService.issueOffer(
                operationsId,
                first.getId()
        );

        mockMvc.perform(
                get(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(adminId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id")
                        .value(second.getId().toString()))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[1].id")
                        .value(first.getId().toString()))
                .andExpect(jsonPath("$[1].version").value(1))
                .andExpect(jsonPath("$[1].status").value("ISSUED"));
    }

    // ==========================================
    // TEST 20: BORROWER CANNOT USE STAFF LIST
    // ==========================================

    @Test
    void borrowerCannotRetrieveStaffOfferList()
            throws Exception {

        createDraft();

        mockMvc.perform(
                get(APPLICATION_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // TEST 21: UNAUTHENTICATED LIST
    // ==========================================

    @Test
    void unauthenticatedStaffListIsRejected()
            throws Exception {

        mockMvc.perform(
                get(APPLICATION_ENDPOINT, applicationId)
        )
                .andExpect(status().isUnauthorized());
    }

    // ==========================================
    // TEST 22: SUCCESSFUL OFFER ISSUANCE
    // ==========================================

    @Test
    void operationsCanIssueDraftOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        UUID offerId = draft.getId();

        mockMvc.perform(
                post(ISSUE_ENDPOINT, offerId)
                        .with(authenticate(operationsId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(offerId.toString()))
                .andExpect(jsonPath("$.status")
                        .value("ISSUED"))
                .andExpect(jsonPath("$.totalRepayment")
                        .value(106618.53));

        assertEquals(
                "ISSUED",
                getOfferStatus(offerId)
        );

        assertEquals(
                1L,
                countAuditEvents(offerId, "ISSUED")
        );

        assertAuditActor(
                offerId,
                "ISSUED",
                operationsId
        );

        assertEquals(
                12L,
                countInstallments(offerId)
        );
    }

    // ==========================================
    // TEST 23: UNAUTHENTICATED ISSUANCE
    // ==========================================

    @Test
    void unauthenticatedIssuanceIsRejected()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
        )
                .andExpect(status().isUnauthorized());

        assertNotIssued(draft.getId());
    }

    // ==========================================
    // TEST 24: BORROWER ISSUANCE RESTRICTION
    // ==========================================

    @Test
    void borrowerCannotIssueOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());

        assertNotIssued(draft.getId());
    }

    // ==========================================
    // TEST 25: DISABLED STAFF ISSUANCE
    // ==========================================

    @Test
    void disabledStaffCannotIssueOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
                        .with(authenticate(disabledStaffId))
        )
                .andExpect(status().isForbidden());

        assertNotIssued(draft.getId());
    }

    // ==========================================
    // TEST 26: UNKNOWN OFFER
    // ==========================================

    @Test
    void unknownOfferCannotBeIssued()
            throws Exception {

        mockMvc.perform(
                post(ISSUE_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(adminId))
        )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // TEST 27: DUPLICATE ISSUANCE
    // ==========================================

    @Test
    void duplicateIssuanceIsRejected()
            throws Exception {

        LoanOffer draft = createDraft();

        offerService.issueOffer(
                adminId,
                draft.getId()
        );

        mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
                        .with(authenticate(operationsId))
        )
                .andExpect(status().isConflict());

        assertEquals(
                "ISSUED",
                getOfferStatus(draft.getId())
        );

        assertEquals(
                1L,
                countAuditEvents(
                        draft.getId(),
                        "ISSUED"
                )
        );

        assertAuditActor(
                draft.getId(),
                "ISSUED",
                adminId
        );
    }

    // ==========================================
    // TEST 28: CONFLICTING OFFER VERSION
    // ==========================================

    @Test
    void secondOfferVersionCannotBeIssued()
            throws Exception {

        LoanOffer first = createDraft();

        LoanOffer second = createDraft();

        offerService.issueOffer(
                adminId,
                first.getId()
        );

        mockMvc.perform(
                post(ISSUE_ENDPOINT, second.getId())
                        .with(authenticate(operationsId))
        )
                .andExpect(status().isConflict());

        assertEquals(
                "ISSUED",
                getOfferStatus(first.getId())
        );

        assertNotIssued(second.getId());
    }

    // ==========================================
    // JWT AUTHENTICATION HELPER
    // ==========================================

    private RequestPostProcessor authenticate(UUID userId) {

        return jwt().jwt(token ->
                token.subject(userId.toString())
        );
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
                "operations-api-"
                        + id
                        + "@example.com"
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
                "Operations REST API verification"
        );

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

    // ==========================================
    // DATABASE ASSERTIONS
    // ==========================================

    private long countOffers(UUID applicationId) {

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

    private long countInstallments(UUID offerId) {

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

    private long countAuditEvents(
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

    private void assertAuditActor(
            UUID offerId,
            String action,
            UUID expectedActor) {

        UUID actor = jdbcTemplate.queryForObject(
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

        assertEquals(expectedActor, actor);
    }

    private String getOfferStatus(UUID offerId) {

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

    private void assertNotIssued(UUID offerId) {

        assertEquals(
                "DRAFT",
                getOfferStatus(offerId)
        );

        assertEquals(
                0L,
                countAuditEvents(offerId, "ISSUED")
        );

        assertEquals(
                1L,
                countAuditEvents(
                        offerId,
                        "DRAFT_CREATED"
                )
        );

        assertEquals(
                12L,
                countInstallments(offerId)
        );
    }
}
