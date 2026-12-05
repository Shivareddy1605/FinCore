
package com.fincore.api.controller;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
class LoanOfferBorrowerControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private UserAccountRepository userRepository;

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

    private static final int TENURE = 12;

    private static final String LIST_ENDPOINT =
            "/api/loan-applications/{applicationId}/offers";

    private static final String DETAIL_ENDPOINT =
            "/api/loan-offers/{offerId}";

    private static final String SCHEDULE_ENDPOINT =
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

        borrowerId = createUser("BORROWER");

        otherBorrowerId = createUser("BORROWER");

        adminId = createUser("ADMIN");

        operationsId = createUser("OPERATIONS");

        applicationId = createApprovedApplication();
    }

    // ==========================================
    // BORROWER OFFER LIST
    // ==========================================

    @Test
    void borrowerCanListOwnIssuedOffers()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        createDraft();

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(issued.getId().toString()))
                .andExpect(jsonPath("$[0].status")
                        .value("ISSUED"));
    }

    @Test
    void draftOnlyApplicationReturnsEmptyList()
            throws Exception {

        createDraft();

        createDraft();

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anotherBorrowerCannotListOffers()
            throws Exception {

        createIssuedOffer();

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(otherBorrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedListIsRejected()
            throws Exception {

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
        )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownApplicationReturnsNotFound()
            throws Exception {

        mockMvc.perform(
                get(LIST_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // INDIVIDUAL OFFER RETRIEVAL
    // ==========================================

    @Test
    void borrowerCanRetrieveOfferDetails()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(issued.getId().toString()))
                .andExpect(jsonPath("$.applicationId")
                        .value(applicationId.toString()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("ISSUED"))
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
    }

    @Test
    void anotherBorrowerCannotRetrieveOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .with(authenticate(otherBorrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void borrowerCannotRetrieveDraftOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, draft.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownOfferReturnsNotFound()
            throws Exception {

        mockMvc.perform(
                get(DETAIL_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedOfferDetailsAreRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
        )
                .andExpect(status().isUnauthorized());
    }

    // ==========================================
    // REPAYMENT SCHEDULE RETRIEVAL
    // ==========================================

    @Test
    void borrowerCanRetrieveRepaymentSchedule()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offerId")
                        .value(issued.getId().toString()))
                .andExpect(jsonPath("$.tenureMonths")
                        .value(12))
                .andExpect(jsonPath("$.principalAmount")
                        .value(100000.00))
                .andExpect(jsonPath("$.totalInterest")
                        .value(6618.53))
                .andExpect(jsonPath("$.totalRepayment")
                        .value(106618.53))
                .andExpect(jsonPath("$.installments.length()")
                        .value(12))
                .andExpect(jsonPath(
                        "$.installments[0].installmentNumber")
                        .value(1))
                .andExpect(jsonPath(
                        "$.installments[0].openingBalance")
                        .value(100000.00))
                .andExpect(jsonPath(
                        "$.installments[11].installmentNumber")
                        .value(12))
                .andExpect(jsonPath(
                        "$.installments[11].closingBalance")
                        .value(0.0));

        assertFinancialIntegrity(issued.getId());
    }

    @Test
    void anotherBorrowerCannotRetrieveSchedule()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .with(authenticate(otherBorrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void draftRepaymentScheduleIsHidden()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, draft.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedScheduleAccessIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
        )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownOfferScheduleReturnsNotFound()
            throws Exception {

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // BORROWER ACCEPTANCE
    // ==========================================

    @Test
    void borrowerCanAcceptOwnIssuedOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(offerId.toString()))
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"))
                .andExpect(jsonPath("$.totalRepayment")
                        .value(106618.53))
                .andExpect(jsonPath("$.createdAt")
                        .isNotEmpty());

        assertEquals(
                "ACCEPTED",
                getOfferStatus(offerId)
        );

        assertEquals(
                1L,
                countAuditEvents(offerId, "ACCEPTED")
        );

        UUID actor = jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'ACCEPTED'
                """,
                UUID.class,
                offerId
        );

        assertEquals(borrowerId, actor);

        assertEquals(
                1L,
                countAuditEvents(offerId, "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                countAuditEvents(offerId, "ISSUED")
        );

        assertFinancialIntegrity(offerId);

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

    @Test
    void anotherBorrowerCannotAcceptOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .with(authenticate(otherBorrowerId))
        )
                .andExpect(status().isNotFound());

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    @Test
    void unauthenticatedAcceptanceIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
        )
                .andExpect(status().isUnauthorized());

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    @Test
    void duplicateAcceptanceIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isConflict());

        assertEquals(
                "ACCEPTED",
                getOfferStatus(offerId)
        );

        assertEquals(
                1L,
                countAuditEvents(offerId, "ACCEPTED")
        );

        assertFinancialIntegrity(offerId);
    }

    @Test
    void draftOfferCannotBeAccepted()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, draft.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isConflict());

        assertNotAccepted(
                draft.getId(),
                "DRAFT"
        );
    }

    @Test
    void unknownOfferCannotBeAccepted()
            throws Exception {

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, UUID.randomUUID())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // TERMINAL OFFER RESTRICTIONS
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "EXPIRED",
            "WITHDRAWN"
    })
    void terminalOffersCannotBeAccepted(String state)
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        if ("EXPIRED".equals(state)) {

            issued.expire();

        } else {

            issued.withdraw();
        }

        offerRepository.saveAndFlush(issued);

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isConflict());

        assertNotAccepted(
                issued.getId(),
                state
        );
    }

    // ==========================================
    // ACCOUNT ROLE RESTRICTIONS
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "ADMIN",
            "OPERATIONS"
    })
    void staffCannotUseBorrowerEndpoints(String role)
            throws Exception {

        UUID staffId = "ADMIN".equals(role)
                ? adminId
                : operationsId;

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(staffId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .with(authenticate(staffId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .with(authenticate(staffId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .with(authenticate(staffId))
        )
                .andExpect(status().isForbidden());

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    @Test
    void disabledBorrowerCannotUseOfferEndpoints()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UserAccount borrower = userRepository
                .findById(borrowerId)
                .orElseThrow();

        borrower.setStatus("DISABLED");

        userRepository.saveAndFlush(borrower);

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isForbidden());

        assertNotAccepted(
                issued.getId(),
                "ISSUED"
        );
    }

    // ==========================================
    // ACCEPTED OFFER VISIBILITY
    // ==========================================

    @Test
    void acceptedOfferAndScheduleRemainAccessible()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        offerService.acceptOffer(
                borrowerId,
                offerId
        );

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status")
                        .value("ACCEPTED"));

        mockMvc.perform(
                get(DETAIL_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"));

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installments.length()")
                        .value(12));

        assertEquals(
                1L,
                countAuditEvents(offerId, "ACCEPTED")
        );

        assertFinancialIntegrity(offerId);
    }

    // ==========================================
    // READ OPERATIONS MUST NOT CHANGE STATE
    // ==========================================

    @Test
    void retrievalDoesNotModifyOfferOrAuditHistory()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        mockMvc.perform(
                get(LIST_ENDPOINT, applicationId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk());

        mockMvc.perform(
                get(DETAIL_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, offerId)
                        .with(authenticate(borrowerId))
        )
                .andExpect(status().isOk());

        assertEquals(
                "ISSUED",
                getOfferStatus(offerId)
        );

        Long auditCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_audit
                WHERE offer_id = ?
                """,
                Long.class,
                offerId
        );

        assertNotNull(auditCount);

        assertEquals(2L, auditCount.longValue());

        assertFinancialIntegrity(offerId);

        System.out.println();
        System.out.println(
                "=== BORROWER API RETRIEVAL VERIFIED ==="
        );
        System.out.println("Offer status: ISSUED");
        System.out.println("Original audit records: 2");
        System.out.println("New audit records: 0");
        System.out.println("Financial integrity: VERIFIED");
        System.out.println(
                "======================================"
        );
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

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "borrower-offer-api-"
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
                "Borrower REST API verification"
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
    // DATABASE ASSERTIONS
    // ==========================================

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

    private void assertNotAccepted(
            UUID offerId,
            String expectedStatus) {

        assertEquals(
                expectedStatus,
                getOfferStatus(offerId)
        );

        assertEquals(
                0L,
                countAuditEvents(offerId, "ACCEPTED")
        );

        assertFinancialIntegrity(offerId);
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
                            new BigDecimal("6618.53"),
                            rs.getBigDecimal("total_interest")
                    );

                    assertMoneyEquals(
                            new BigDecimal("106618.53"),
                            rs.getBigDecimal("total_repayment")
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
                            12L,
                            rs.getLong("installments")
                    );

                    assertMoneyEquals(
                            PRINCIPAL,
                            rs.getBigDecimal("principal")
                    );

                    assertMoneyEquals(
                            new BigDecimal("6618.53"),
                            rs.getBigDecimal("interest")
                    );

                    assertMoneyEquals(
                            new BigDecimal("106618.53"),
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
                          AND installment_number = 12
                        """,
                        BigDecimal.class,
                        offerId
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
