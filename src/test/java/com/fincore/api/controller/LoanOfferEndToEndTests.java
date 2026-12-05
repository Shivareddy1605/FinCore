
package com.fincore.api.controller;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.JwtService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class LoanOfferEndToEndTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UserAccount borrower;
    private UserAccount otherBorrower;
    private UserAccount admin;
    private UserAccount operations;

    private UUID applicationId;

    private String borrowerToken;
    private String otherBorrowerToken;
    private String adminToken;
    private String operationsToken;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    private static final String STAFF_ENDPOINT =
            "/api/operations/loan-applications/{applicationId}/offers";

    private static final String ISSUE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/issue";

    private static final String BORROWER_LIST_ENDPOINT =
            "/api/loan-applications/{applicationId}/offers";

    private static final String DETAIL_ENDPOINT =
            "/api/loan-offers/{offerId}";

    private static final String SCHEDULE_ENDPOINT =
            "/api/loan-offers/{offerId}/schedule";

    private static final String ACCEPT_ENDPOINT =
            "/api/loan-offers/{offerId}/accept";

    private static final String VALID_REQUEST = """
            {
                "principalAmount": 100000.00,
                "annualInterestRate": 12.0000,
                "tenureMonths": 12
            }
            """;

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrower = createUser("BORROWER");

        otherBorrower = createUser("BORROWER");

        admin = createUser("ADMIN");

        operations = createUser("OPERATIONS");

        applicationId = createApprovedApplication();

        borrowerToken = jwtService.generateToken(borrower);

        otherBorrowerToken =
                jwtService.generateToken(otherBorrower);

        adminToken = jwtService.generateToken(admin);

        operationsToken =
                jwtService.generateToken(operations);
    }

    // ==========================================
    // COMPLETE COMMITTED OFFER LIFECYCLE
    // ==========================================

    @Test
    void completeLoanOfferLifecycleThroughAuthenticatedApis()
            throws Exception {

        // 1. ADMIN creates the initial draft.

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(adminToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        UUID firstOfferId = findOfferByVersion(1);

        assertEquals(
                "DRAFT",
                getOfferStatus(firstOfferId)
        );

        assertAuditActor(
                firstOfferId,
                "DRAFT_CREATED",
                admin.getId()
        );

        assertFinancialIntegrity(firstOfferId);

        OffsetDateTime originalCreatedAt =
                getCreatedAt(firstOfferId);

        assertNotNull(originalCreatedAt);

        System.out.println(
                "STEP 1: Draft creation committed"
        );

        // 2. OPERATIONS creates another draft version.

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(operationsToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        UUID secondOfferId = findOfferByVersion(2);

        assertNotEquals(firstOfferId, secondOfferId);

        assertFinancialIntegrity(secondOfferId);

        // 3. Staff retrieves both versions.

        mockMvc.perform(
                get(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(adminToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[1].version").value(1));

        // Borrower cannot view either internal draft.

        mockMvc.perform(
                get(BORROWER_LIST_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(
                get(DETAIL_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isNotFound());

        System.out.println(
                "STEP 2: Versioning and draft visibility verified"
        );

        // 4. OPERATIONS issues the first offer.

        mockMvc.perform(
                post(ISSUE_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(operationsToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        assertEquals(
                "ISSUED",
                getOfferStatus(firstOfferId)
        );

        assertAuditActor(
                firstOfferId,
                "ISSUED",
                operations.getId()
        );

        assertEquals(1L, activeOfferCount());

        assertFinancialIntegrity(firstOfferId);

        System.out.println(
                "STEP 3: Offer issuance committed"
        );

        // 5. A conflicting offer cannot be issued.

        mockMvc.perform(
                post(ISSUE_ENDPOINT, secondOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(adminToken)
                        )
        )
                .andExpect(status().isConflict());

        assertEquals(
                "DRAFT",
                getOfferStatus(secondOfferId)
        );

        assertEquals(
                0L,
                auditCount(secondOfferId, "ISSUED")
        );

        // 6. Borrower retrieves the issued offer.

        mockMvc.perform(
                get(BORROWER_LIST_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(firstOfferId.toString()))
                .andExpect(jsonPath("$[0].status")
                        .value("ISSUED"));

        mockMvc.perform(
                get(DETAIL_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principalAmount")
                        .value(100000.00))
                .andExpect(jsonPath("$.annualInterestRate")
                        .value(12.0))
                .andExpect(jsonPath("$.totalInterest")
                        .value(6618.53))
                .andExpect(jsonPath("$.totalRepayment")
                        .value(106618.53));

        // 7. Borrower retrieves contractual installments.

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installments.length()")
                        .value(TENURE))
                .andExpect(jsonPath(
                        "$.installments[0].openingBalance")
                        .value(100000.00))
                .andExpect(jsonPath(
                        "$.installments[11].closingBalance")
                        .value(0.0));

        System.out.println(
                "STEP 4: Borrower offer and schedule verified"
        );

        // 8. Unauthorized borrower cannot access the offer.

        mockMvc.perform(
                get(DETAIL_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(otherBorrowerToken)
                        )
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(otherBorrowerToken)
                        )
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(otherBorrowerToken)
                        )
        )
                .andExpect(status().isNotFound());

        assertEquals(
                "ISSUED",
                getOfferStatus(firstOfferId)
        );

        assertEquals(
                0L,
                auditCount(firstOfferId, "ACCEPTED")
        );

        System.out.println(
                "STEP 5: Unauthorized access rejected"
        );

        // 9. Owner accepts the issued offer.

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"))
                .andExpect(jsonPath("$.id")
                        .value(firstOfferId.toString()))
                .andExpect(jsonPath("$.createdAt")
                        .isNotEmpty());

        assertEquals(
                "ACCEPTED",
                getOfferStatus(firstOfferId)
        );

        assertAuditActor(
                firstOfferId,
                "ACCEPTED",
                borrower.getId()
        );

        System.out.println(
                "STEP 6: Borrower acceptance committed"
        );

        // 10. Duplicate acceptance is rejected.

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isConflict());

        assertEquals(
                1L,
                auditCount(firstOfferId, "ACCEPTED")
        );

        // 11. Accepted offer blocks replacement issuance.

        mockMvc.perform(
                post(ISSUE_ENDPOINT, secondOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(operationsToken)
                        )
        )
                .andExpect(status().isConflict());

        assertEquals(
                "DRAFT",
                getOfferStatus(secondOfferId)
        );

        // 12. Accepted offer remains visible.

        mockMvc.perform(
                get(DETAIL_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"));

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, firstOfferId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installments.length()")
                        .value(TENURE));

        // 13. Independently verify final committed state.

        assertEquals(2L, totalOfferCount());

        assertEquals(1L, activeOfferCount());

        assertEquals(
                "ACCEPTED",
                getOfferStatus(firstOfferId)
        );

        assertEquals(
                "DRAFT",
                getOfferStatus(secondOfferId)
        );

        assertEquals(
                1L,
                auditCount(firstOfferId, "DRAFT_CREATED")
        );

        assertEquals(
                1L,
                auditCount(firstOfferId, "ISSUED")
        );

        assertEquals(
                1L,
                auditCount(firstOfferId, "ACCEPTED")
        );

        assertEquals(
                1L,
                auditCount(secondOfferId, "DRAFT_CREATED")
        );

        assertEquals(
                0L,
                auditCount(secondOfferId, "ISSUED")
        );

        assertEquals(
                0L,
                auditCount(secondOfferId, "ACCEPTED")
        );

        assertEquals(
                3L,
                totalAuditCount(firstOfferId)
        );

        assertEquals(
                1L,
                totalAuditCount(secondOfferId)
        );

        assertAuditActor(
                firstOfferId,
                "DRAFT_CREATED",
                admin.getId()
        );

        assertAuditActor(
                firstOfferId,
                "ISSUED",
                operations.getId()
        );

        assertAuditActor(
                firstOfferId,
                "ACCEPTED",
                borrower.getId()
        );

        assertAuditActor(
                secondOfferId,
                "DRAFT_CREATED",
                operations.getId()
        );

        assertEquals(
                originalCreatedAt,
                getCreatedAt(firstOfferId)
        );

        assertFinancialIntegrity(firstOfferId);

        assertFinancialIntegrity(secondOfferId);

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

        System.out.println();

        System.out.println(
                "=== END-TO-END LOAN OFFER LIFECYCLE VERIFIED ==="
        );

        System.out.println("Real signed JWT authentication: VERIFIED");

        System.out.println("Offer creation and versioning: VERIFIED");

        System.out.println("Internal draft protection: VERIFIED");

        System.out.println("Offer issuance: COMMITTED");

        System.out.println("Borrower acceptance: COMMITTED");

        System.out.println("Cross-borrower access: REJECTED");

        System.out.println("Duplicate acceptance: REJECTED");

        System.out.println("Conflicting issuance: REJECTED");

        System.out.println("Total offers: 2");

        System.out.println("Active offers: 1");

        System.out.println("Accepted offer audits: 3");

        System.out.println("Remaining draft audits: 1");

        System.out.println("Total repayment installments: 24");

        System.out.println("Financial integrity: VERIFIED");

        System.out.println("Creation timestamp: PRESERVED");

        System.out.println("Application status: APPROVED");

        System.out.println(
                "==============================================="
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UserAccount createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "offer-e2e-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

        return userRepository.saveAndFlush(user);
    }

    private UUID createApprovedApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrower.getId());

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "End-to-end loan offer verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private String bearer(String token) {

        return "Bearer " + token;
    }

    // ==========================================
    // DATABASE VERIFICATION
    // ==========================================

    private UUID findOfferByVersion(int version) {

        return jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM loan_offers
                WHERE application_id = ?
                  AND version = ?
                """,
                UUID.class,
                applicationId,
                version
        );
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

    private OffsetDateTime getCreatedAt(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT created_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) ->
                        rs.getObject(1, OffsetDateTime.class),
                offerId
        );
    }

    private long totalOfferCount() {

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

    private long totalAuditCount(UUID offerId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_audit
                WHERE offer_id = ?
                """,
                Long.class,
                offerId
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

    private record ScheduleRow(
            int installmentNumber,
            BigDecimal openingBalance,
            BigDecimal installmentAmount,
            BigDecimal principalAmount,
            BigDecimal interestAmount,
            BigDecimal closingBalance
    ) {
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

        List<ScheduleRow> schedule = jdbcTemplate.query(
                """
                SELECT
                    installment_number,
                    opening_balance,
                    installment_amount,
                    principal_amount,
                    interest_amount,
                    closing_balance
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                ORDER BY installment_number
                """,
                (rs, rowNum) -> new ScheduleRow(
                        rs.getInt("installment_number"),
                        rs.getBigDecimal("opening_balance"),
                        rs.getBigDecimal("installment_amount"),
                        rs.getBigDecimal("principal_amount"),
                        rs.getBigDecimal("interest_amount"),
                        rs.getBigDecimal("closing_balance")
                ),
                offerId
        );

        assertEquals(TENURE, schedule.size());

        BigDecimal totalPrincipal = BigDecimal.ZERO;

        BigDecimal totalInterest = BigDecimal.ZERO;

        BigDecimal totalRepayment = BigDecimal.ZERO;

        BigDecimal expectedOpening = PRINCIPAL;

        for (int i = 0; i < schedule.size(); i++) {

            ScheduleRow row = schedule.get(i);

            assertEquals(
                    i + 1,
                    row.installmentNumber()
            );

            assertMoneyEquals(
                    expectedOpening,
                    row.openingBalance()
            );

            assertMoneyEquals(
                    row.principalAmount()
                            .add(row.interestAmount()),
                    row.installmentAmount()
            );

            assertMoneyEquals(
                    row.openingBalance()
                            .subtract(row.principalAmount()),
                    row.closingBalance()
            );

            totalPrincipal = totalPrincipal.add(
                    row.principalAmount()
            );

            totalInterest = totalInterest.add(
                    row.interestAmount()
            );

            totalRepayment = totalRepayment.add(
                    row.installmentAmount()
            );

            expectedOpening = row.closingBalance();
        }

        assertMoneyEquals(PRINCIPAL, totalPrincipal);

        assertMoneyEquals(TOTAL_INTEREST, totalInterest);

        assertMoneyEquals(TOTAL_REPAYMENT, totalRepayment);

        assertMoneyEquals(BigDecimal.ZERO, expectedOpening);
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

    /*
     * No outer @Transactional annotation.
     *
     * Each state-changing HTTP request executes
     * and commits its own service transaction.
     *
     * Committed fixtures are retained because
     * repayment schedules and audit records
     * are immutable.
     */
}
