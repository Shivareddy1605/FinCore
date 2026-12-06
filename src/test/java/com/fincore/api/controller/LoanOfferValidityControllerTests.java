
package com.fincore.api.controller;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.JwtService;
import com.fincore.api.service.LoanOfferService;
import com.fincore.api.service.LoanOfferValidityPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOfferValidityControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanOfferValidityPolicy validityPolicy;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UserAccount borrower;
    private UserAccount otherBorrower;
    private UserAccount staff;

    private UUID applicationId;

    private String borrowerToken;
    private String otherBorrowerToken;
    private String staffToken;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String STAFF_ENDPOINT =
            "/api/operations/loan-applications/{applicationId}/offers";

    private static final String ISSUE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/issue";

    private static final String BORROWER_LIST_ENDPOINT =
            "/api/loan-applications/{applicationId}/offers";

    private static final String DETAIL_ENDPOINT =
            "/api/loan-offers/{offerId}";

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

        staff = createUser("OPERATIONS");

        applicationId = createApplication();

        borrowerToken =
                jwtService.generateToken(borrower);

        otherBorrowerToken =
                jwtService.generateToken(otherBorrower);

        staffToken =
                jwtService.generateToken(staff);
    }

    // ==========================================
    // TEST 1: DRAFT RESPONSE TIMESTAMPS
    // ==========================================

    @Test
    void draftCreationResponseHasNoValidityTimestamps()
            throws Exception {

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(staffToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status")
                        .value("DRAFT"))
                .andExpect(jsonPath("$.createdAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$.issuedAt")
                        .doesNotExist())
                .andExpect(jsonPath("$.expiresAt")
                        .doesNotExist());
    }

    // ==========================================
    // TEST 2: ISSUANCE RESPONSE TIMESTAMPS
    // ==========================================

    @Test
    void issuanceResponseContainsBothValidityTimestamps()
            throws Exception {

        LoanOffer draft = createDraft();

        MvcResult result = mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(staffToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ISSUED"))
                .andExpect(jsonPath("$.issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$.expiresAt")
                        .isNotEmpty())
                .andReturn();

        assertResponseValidity(
                result,
                "$",
                draft.getId()
        );
    }

    // ==========================================
    // TEST 3: STAFF LIST RESPONSE
    // ==========================================

    @Test
    void staffListContainsPersistedValidityTimestamps()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        MvcResult result = mockMvc.perform(
                get(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(staffToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()")
                        .value(1))
                .andExpect(jsonPath("$[0].issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$[0].expiresAt")
                        .isNotEmpty())
                .andReturn();

        assertResponseValidity(
                result,
                "$[0]",
                issued.getId()
        );
    }

    // ==========================================
    // TEST 4: BORROWER LIST RESPONSE
    // ==========================================

    @Test
    void borrowerListContainsPersistedValidityTimestamps()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        MvcResult result = mockMvc.perform(
                get(
                        BORROWER_LIST_ENDPOINT,
                        applicationId
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()")
                        .value(1))
                .andExpect(jsonPath("$[0].issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$[0].expiresAt")
                        .isNotEmpty())
                .andReturn();

        assertResponseValidity(
                result,
                "$[0]",
                issued.getId()
        );
    }

    // ==========================================
    // TEST 5: BORROWER DETAIL RESPONSE
    // ==========================================

    @Test
    void borrowerDetailContainsPersistedValidityTimestamps()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        MvcResult result = mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$.expiresAt")
                        .isNotEmpty())
                .andReturn();

        assertResponseValidity(
                result,
                "$",
                issued.getId()
        );
    }

    // ==========================================
    // TEST 6: ACCEPTANCE PRESERVES TIMESTAMPS
    // ==========================================

    @Test
    void acceptanceResponsePreservesOriginalValidity()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        ValiditySnapshot before =
                readValidity(issued.getId());

        MvcResult result = mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"))
                .andExpect(jsonPath("$.issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$.expiresAt")
                        .isNotEmpty())
                .andReturn();

        ValiditySnapshot after =
                readValidity(issued.getId());

        assertEquals(before, after);

        assertResponseValidity(
                result,
                "$",
                issued.getId()
        );
    }

    // ==========================================
    // TEST 7: CONFIGURED VALIDITY IN API
    // ==========================================

    @Test
    void responseDeadlineMatchesConfiguredValidity()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        MvcResult result = mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andReturn();

        String json =
                result.getResponse().getContentAsString();

        String issuedAtValue =
                JsonPath.read(json, "$.issuedAt");

        String expiresAtValue =
                JsonPath.read(json, "$.expiresAt");

        OffsetDateTime issuedAt =
                OffsetDateTime.parse(issuedAtValue);

        OffsetDateTime expiresAt =
                OffsetDateTime.parse(expiresAtValue);

        assertEquals(
                Duration.ofDays(
                        validityPolicy.getValidityDays()
                ),
                Duration.between(
                        issuedAt,
                        expiresAt
                )
        );
    }

    // ==========================================
    // TEST 8: DRAFT VISIBILITY PROTECTION
    // ==========================================

    @Test
    void borrowerCannotAccessDraftValidityDetails()
            throws Exception {

        LoanOffer draft = createDraft();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, draft.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.issuedAt")
                        .doesNotExist())
                .andExpect(jsonPath("$.expiresAt")
                        .doesNotExist());
    }

    // ==========================================
    // TEST 9: CROSS-BORROWER PROTECTION
    // ==========================================

    @Test
    void anotherBorrowerCannotAccessValidityDetails()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(otherBorrowerToken)
                        )
        )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.issuedAt")
                        .doesNotExist())
                .andExpect(jsonPath("$.expiresAt")
                        .doesNotExist());
    }

    // ==========================================
    // TEST 10: UNAUTHENTICATED ACCESS
    // ==========================================

    @Test
    void unauthenticatedRequestCannotAccessValidityDetails()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
        )
                .andExpect(status().isUnauthorized());
    }

    // ==========================================
    // TEST 11: STAFF LIST DRAFT AND ISSUED OFFERS
    // ==========================================

    @Test
    void staffListDistinguishesDraftAndIssuedValidity()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        createDraft();

        MvcResult result = mockMvc.perform(
                get(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(staffToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()")
                        .value(2))
                .andExpect(jsonPath("$[0].status")
                        .value("DRAFT"))
                .andExpect(jsonPath("$[0].issuedAt")
                        .doesNotExist())
                .andExpect(jsonPath("$[0].expiresAt")
                        .doesNotExist())
                .andExpect(jsonPath("$[1].status")
                        .value("ISSUED"))
                .andExpect(jsonPath("$[1].issuedAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$[1].expiresAt")
                        .isNotEmpty())
                .andReturn();

        assertResponseValidity(
                result,
                "$[1]",
                issued.getId()
        );
    }

    // ==========================================
    // TEST 12: ACCEPTED OFFER REMAINS CONSISTENT
    // ==========================================

    @Test
    void acceptedOfferRetainsValidityAcrossReadEndpoints()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        offerService.acceptOffer(
                borrower.getId(),
                issued.getId()
        );

        MvcResult borrowerDetail = mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"))
                .andReturn();

        MvcResult staffList = mockMvc.perform(
                get(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(staffToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status")
                        .value("ACCEPTED"))
                .andReturn();

        MvcResult borrowerList = mockMvc.perform(
                get(
                        BORROWER_LIST_ENDPOINT,
                        applicationId
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(borrowerToken)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status")
                        .value("ACCEPTED"))
                .andReturn();

        assertResponseValidity(
                borrowerDetail,
                "$",
                issued.getId()
        );

        assertResponseValidity(
                staffList,
                "$[0]",
                issued.getId()
        );

        assertResponseValidity(
                borrowerList,
                "$[0]",
                issued.getId()
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UserAccount createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "validity-controller-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

        return userRepository.saveAndFlush(user);
    }

    private UUID createApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(borrower.getId());

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Loan offer validity API verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                staff.getId(),
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = createDraft();

        return offerService.issueOffer(
                staff.getId(),
                draft.getId()
        );
    }

    private String bearer(String token) {

        return "Bearer " + token;
    }

    // ==========================================
    // DATABASE TIMESTAMP VERIFICATION
    // ==========================================

    private record ValiditySnapshot(
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
    }

    private ValiditySnapshot readValidity(
            UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT issued_at, expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new ValiditySnapshot(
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

    private void assertResponseValidity(
            MvcResult result,
            String jsonPath,
            UUID offerId) throws Exception {

        String json =
                result.getResponse().getContentAsString();

        String issuedAtValue =
                JsonPath.read(
                        json,
                        jsonPath + ".issuedAt"
                );

        String expiresAtValue =
                JsonPath.read(
                        json,
                        jsonPath + ".expiresAt"
                );

        assertNotNull(issuedAtValue);

        assertNotNull(expiresAtValue);

        OffsetDateTime responseIssuedAt =
                OffsetDateTime.parse(issuedAtValue);

        OffsetDateTime responseExpiresAt =
                OffsetDateTime.parse(expiresAtValue);

        ValiditySnapshot stored =
                readValidity(offerId);

        assertNotNull(stored);

        assertNotNull(stored.issuedAt());

        assertNotNull(stored.expiresAt());

        assertEquals(
                stored.issuedAt().toInstant(),
                responseIssuedAt.toInstant(),
                "API issuance timestamp must match database"
        );

        assertEquals(
                stored.expiresAt().toInstant(),
                responseExpiresAt.toInstant(),
                "API expiration timestamp must match database"
        );

        assertTrue(
                responseExpiresAt.isAfter(
                        responseIssuedAt
                )
        );

        assertEquals(
                Duration.ofDays(
                        validityPolicy.getValidityDays()
                ),
                Duration.between(
                        responseIssuedAt,
                        responseExpiresAt
                )
        );
    }
}
