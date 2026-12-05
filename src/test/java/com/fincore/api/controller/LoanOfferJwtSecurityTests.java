
package com.fincore.api.controller;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.JwtService;
import com.fincore.api.service.LoanOfferService;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOfferJwtSecurityTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${fincore.jwt.issuer}")
    private String issuer;

    private UserAccount borrower;
    private UserAccount otherBorrower;
    private UserAccount admin;
    private UserAccount operations;

    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String STAFF_ENDPOINT =
            "/api/operations/loan-applications/{applicationId}/offers";

    private static final String ISSUE_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/issue";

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

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: VALID SIGNED ADMIN TOKEN
    // ==========================================

    @Test
    void validAdminTokenCanCreateDraft()
            throws Exception {

        String token = jwtService.generateToken(admin);

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status")
                        .value("DRAFT"))
                .andExpect(jsonPath("$.createdAt")
                        .isNotEmpty());

        assertEquals(1L, countOffers());
    }

    // ==========================================
    // TEST 2: VALID OPERATIONS TOKEN
    // ==========================================

    @Test
    void validOperationsTokenCanIssueOffer()
            throws Exception {

        LoanOffer draft = createDraft();

        String token =
                jwtService.generateToken(operations);

        mockMvc.perform(
                post(ISSUE_ENDPOINT, draft.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ISSUED"));

        assertEquals(
                "ISSUED",
                getOfferStatus(draft.getId())
        );

        assertEquals(
                1L,
                auditCount(draft.getId(), "ISSUED")
        );
    }

    // ==========================================
    // TEST 3: VALID BORROWER TOKEN
    // ==========================================

    @Test
    void validBorrowerTokenCanRetrieveOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token =
                jwtService.generateToken(borrower);

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(issued.getId().toString()))
                .andExpect(jsonPath("$.status")
                        .value("ISSUED"));

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installments.length()")
                        .value(12));
    }

    // ==========================================
    // TEST 4: SIGNED TOKEN ACCEPTANCE
    // ==========================================

    @Test
    void validBorrowerTokenCanAcceptOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token =
                jwtService.generateToken(borrower);

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("ACCEPTED"));

        assertEquals(
                "ACCEPTED",
                getOfferStatus(issued.getId())
        );

        assertEquals(
                1L,
                auditCount(issued.getId(), "ACCEPTED")
        );

        UUID actor = jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'ACCEPTED'
                """,
                UUID.class,
                issued.getId()
        );

        assertEquals(borrower.getId(), actor);
    }

    // ==========================================
    // TEST 5: INVALID SIGNATURE
    // ==========================================

    @Test
    void tokenSignedWithDifferentSecretIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        JwtEncoder foreignEncoder =
                createForeignEncoder();

        Instant now = Instant.now();

        String token = signToken(
                foreignEncoder,
                borrower.getId(),
                "BORROWER",
                issuer,
                now,
                now.plusSeconds(600)
        );

        assertUnauthorizedAcceptance(
                token,
                issued.getId()
        );
    }

    // ==========================================
    // TEST 6: EXPIRED TOKEN
    // ==========================================

    @Test
    void expiredTokenIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                borrower.getId(),
                "BORROWER",
                issuer,
                now.minusSeconds(900),
                now.minusSeconds(300)
        );

        assertUnauthorizedAcceptance(
                token,
                issued.getId()
        );
    }

    // ==========================================
    // TEST 7: INCORRECT ISSUER
    // ==========================================

    @Test
    void tokenWithIncorrectIssuerIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                borrower.getId(),
                "BORROWER",
                "untrusted-issuer",
                now,
                now.plusSeconds(600)
        );

        assertUnauthorizedAcceptance(
                token,
                issued.getId()
        );
    }

    // ==========================================
    // TEST 8: TAMPERED PAYLOAD
    // ==========================================

    @Test
    void tamperedTokenPayloadIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String originalToken =
                jwtService.generateToken(otherBorrower);

        String[] parts = originalToken.split("\\.");

        assertEquals(3, parts.length);

        String payload = new String(
                Base64.getUrlDecoder().decode(parts[1]),
                StandardCharsets.UTF_8
        );

        // Simulate an attacker changing the subject
        // without producing a valid new signature.

        String modifiedPayload = payload.replace(
                otherBorrower.getId().toString(),
                borrower.getId().toString()
        );

        assertNotEquals(payload, modifiedPayload);

        String encodedPayload =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                modifiedPayload.getBytes(
                                        StandardCharsets.UTF_8)
                        );

        String tamperedToken =
                parts[0]
                        + "."
                        + encodedPayload
                        + "."
                        + parts[2];

        assertUnauthorizedAcceptance(
                tamperedToken,
                issued.getId()
        );
    }

    // ==========================================
    // TEST 9: TAMPERED SIGNATURE
    // ==========================================

    @Test
    void tamperedTokenSignatureIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token =
                jwtService.generateToken(borrower);

        String[] parts = token.split("\\.");

        assertEquals(3, parts.length);

        byte[] signature =
                Base64.getUrlDecoder().decode(parts[2]);

        signature[0] ^= 1;

        String modifiedSignature =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(signature);

        String tamperedToken =
                parts[0]
                        + "."
                        + parts[1]
                        + "."
                        + modifiedSignature;

        assertUnauthorizedAcceptance(
                tamperedToken,
                issued.getId()
        );
    }

    // ==========================================
    // TESTS 10-12: MALFORMED TOKEN
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "invalid-token",
            "abc.def.ghi",
            "not.a.valid.jwt"
    })
    void malformedBearerTokenIsRejected(String token)
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        assertUnauthorizedAcceptance(
                token,
                issued.getId()
        );
    }

    // ==========================================
    // TEST 13: MISSING TOKEN
    // ==========================================

    @Test
    void missingBearerTokenIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
        )
                .andExpect(status().isUnauthorized());

        assertStillIssued(issued.getId());
    }

    // ==========================================
    // TEST 14: BORROWER USING STAFF ENDPOINT
    // ==========================================

    @Test
    void validBorrowerTokenCannotCreateDraft()
            throws Exception {

        String token =
                jwtService.generateToken(borrower);

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isForbidden());

        assertEquals(0L, countOffers());
    }

    // ==========================================
    // TEST 15: STAFF USING BORROWER ENDPOINT
    // ==========================================

    @Test
    void validAdminTokenCannotAcceptBorrowerOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token = jwtService.generateToken(admin);

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isForbidden());

        assertStillIssued(issued.getId());
    }

    // ==========================================
    // TEST 16: DISABLED ACCOUNT WITH VALID TOKEN
    // ==========================================

    @Test
    void previouslyIssuedTokenCannotBypassAccountDisablement()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token =
                jwtService.generateToken(borrower);

        // Token is generated while the account is active.
        // The account is disabled afterwards.

        borrower.setStatus("DISABLED");

        userRepository.saveAndFlush(borrower);

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isForbidden());

        assertStillIssued(issued.getId());
    }

    // ==========================================
    // TEST 17: CROSS-BORROWER ACCESS
    // ==========================================

    @Test
    void validTokenCannotAccessAnotherBorrowersOffer()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        String token =
                jwtService.generateToken(otherBorrower);

        mockMvc.perform(
                get(DETAIL_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                get(SCHEDULE_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isNotFound());

        assertStillIssued(issued.getId());
    }

    // ==========================================
    // TEST 18: DATABASE ROLE IS AUTHORITATIVE
    // ==========================================

    @Test
    void signedAdminClaimCannotOverrideDatabaseBorrowerRole()
            throws Exception {

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                borrower.getId(),
                "ADMIN",
                issuer,
                now,
                now.plusSeconds(600)
        );

        mockMvc.perform(
                post(STAFF_ENDPOINT, applicationId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST)
        )
                .andExpect(status().isForbidden());

        assertEquals(0L, countOffers());

        System.out.println();
        System.out.println(
                "=== JWT ROLE AUTHORIZATION VERIFIED ==="
        );
        System.out.println("Signed token role: ADMIN");
        System.out.println("Database account role: BORROWER");
        System.out.println("Unauthorized operation: HTTP 403");
        System.out.println("Unauthorized offers created: 0");
        System.out.println(
                "======================================="
        );
    }

    // ==========================================
    // TEST 19: UNKNOWN ACCOUNT
    // ==========================================

    @Test
    void validTokenForNonexistentAccountIsRejected()
            throws Exception {

        LoanOffer issued = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                UUID.randomUUID(),
                "BORROWER",
                issuer,
                now,
                now.plusSeconds(600)
        );

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, issued.getId())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isForbidden());

        assertStillIssued(issued.getId());
    }

    // ==========================================
    // JWT HELPERS
    // ==========================================

    private String bearer(String token) {

        return "Bearer " + token;
    }

    private String signToken(
            JwtEncoder encoder,
            UUID subject,
            String role,
            String tokenIssuer,
            Instant issuedAt,
            Instant expiresAt) {

        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(tokenIssuer)
                        .subject(subject.toString())
                        .issuedAt(issuedAt)
                        .expiresAt(expiresAt)
                        .claim("role", role)
                        .build();

        JwsHeader header =
                JwsHeader.with(MacAlgorithm.HS256)
                        .build();

        return encoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();
    }

    private JwtEncoder createForeignEncoder() {

        byte[] randomKey = new byte[32];

        new SecureRandom().nextBytes(randomKey);

        SecretKey foreignSecret =
                new SecretKeySpec(
                        randomKey,
                        "HmacSHA256"
                );

        return new NimbusJwtEncoder(
                new ImmutableSecret<>(foreignSecret)
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UserAccount createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "offer-jwt-security-"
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
                "Real JWT security verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                admin.getId(),
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = createDraft();

        return offerService.issueOffer(
                operations.getId(),
                draft.getId()
        );
    }

    // ==========================================
    // DATABASE ASSERTIONS
    // ==========================================

    private void assertUnauthorizedAcceptance(
            String token,
            UUID offerId)
            throws Exception {

        mockMvc.perform(
                post(ACCEPT_ENDPOINT, offerId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearer(token)
                        )
        )
                .andExpect(status().isUnauthorized());

        assertStillIssued(offerId);
    }

    private void assertStillIssued(UUID offerId) {

        assertEquals(
                "ISSUED",
                getOfferStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "ISSUED")
        );

        assertEquals(
                1L,
                auditCount(offerId, "DRAFT_CREATED")
        );

        Long installments = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                Long.class,
                offerId
        );

        assertNotNull(installments);

        assertEquals(
                12L,
                installments.longValue()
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

    private long countOffers() {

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
}
