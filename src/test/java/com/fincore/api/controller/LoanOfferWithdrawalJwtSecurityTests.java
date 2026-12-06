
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOfferWithdrawalJwtSecurityTests {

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
    private UserAccount admin;
    private UserAccount operations;

    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String WITHDRAW_ENDPOINT =
            "/api/operations/loan-offers/{offerId}/withdraw";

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

        borrower = createUser("BORROWER");

        admin = createUser("ADMIN");

        operations = createUser("OPERATIONS");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: VALID OPERATIONS TOKEN
    // ==========================================

    @Test
    void validOperationsTokenCanWithdrawIssuedOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String token =
                jwtService.generateToken(operations);

        assertSuccessfulWithdrawal(
                offerId,
                token,
                operations.getId()
        );
    }

    // ==========================================
    // TEST 2: VALID ADMIN TOKEN
    // ==========================================

    @Test
    void validAdminTokenCanWithdrawIssuedOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String token =
                jwtService.generateToken(admin);

        assertSuccessfulWithdrawal(
                offerId,
                token,
                admin.getId()
        );
    }

    // ==========================================
    // TEST 3: VALID ADMIN DRAFT WITHDRAWAL
    // ==========================================

    @Test
    void validAdminTokenCanWithdrawDraftOffer()
            throws Exception {

        UUID offerId = createDraft();

        String token =
                jwtService.generateToken(admin);

        assertSuccessfulWithdrawal(
                offerId,
                token,
                admin.getId()
        );

        assertEquals(
                0L,
                auditCount(offerId, "ISSUED")
        );

        assertNull(
                readContract(offerId).get("issued_at")
        );

        assertNull(
                readContract(offerId).get("expires_at")
        );
    }

    // ==========================================
    // TEST 4: VALID BORROWER TOKEN
    // ==========================================

    @Test
    void validBorrowerTokenCannotWithdrawOffer()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String token =
                jwtService.generateToken(borrower);

        assertRejectedWithdrawal(
                offerId,
                token,
                403
        );
    }

    // ==========================================
    // TEST 5: DISABLED STAFF ACCOUNT
    // ==========================================

    @Test
    void existingTokenCannotBypassStaffDisablement()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String token =
                jwtService.generateToken(operations);

        // Disable the account after token issuance.

        operations.setStatus("DISABLED");

        userRepository.saveAndFlush(operations);

        assertRejectedWithdrawal(
                offerId,
                token,
                403
        );
    }

    // ==========================================
    // TEST 6: INVALID SIGNATURE
    // ==========================================

    @Test
    void tokenSignedWithDifferentSecretIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                createForeignEncoder(),
                admin.getId(),
                "ADMIN",
                issuer,
                now,
                now.plusSeconds(600)
        );

        assertRejectedWithdrawal(
                offerId,
                token,
                401
        );
    }

    // ==========================================
    // TEST 7: EXPIRED JWT
    // ==========================================

    @Test
    void expiredStaffTokenIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                admin.getId(),
                "ADMIN",
                issuer,
                now.minusSeconds(900),
                now.minusSeconds(300)
        );

        assertRejectedWithdrawal(
                offerId,
                token,
                401
        );
    }

    // ==========================================
    // TEST 8: INVALID ISSUER
    // ==========================================

    @Test
    void tokenWithIncorrectIssuerIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                admin.getId(),
                "ADMIN",
                "untrusted-issuer",
                now,
                now.plusSeconds(600)
        );

        assertRejectedWithdrawal(
                offerId,
                token,
                401
        );
    }

    // ==========================================
    // TEST 9: TAMPERED TOKEN PAYLOAD
    // ==========================================

    @Test
    void tamperedTokenPayloadIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String originalToken =
                jwtService.generateToken(borrower);

        String[] parts =
                originalToken.split("\\.");

        assertEquals(3, parts.length);

        String originalPayload = new String(
                Base64.getUrlDecoder()
                        .decode(parts[1]),
                StandardCharsets.UTF_8
        );

        String modifiedPayload =
                originalPayload.replace(
                        borrower.getId().toString(),
                        admin.getId().toString()
                );

        assertNotEquals(
                originalPayload,
                modifiedPayload
        );

        String encodedPayload =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                modifiedPayload.getBytes(
                                        StandardCharsets.UTF_8
                                )
                        );

        String tamperedToken =
                parts[0]
                        + "."
                        + encodedPayload
                        + "."
                        + parts[2];

        assertRejectedWithdrawal(
                offerId,
                tamperedToken,
                401
        );
    }

    // ==========================================
    // TEST 10: TAMPERED TOKEN SIGNATURE
    // ==========================================

    @Test
    void tamperedTokenSignatureIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        String originalToken =
                jwtService.generateToken(admin);

        String[] parts =
                originalToken.split("\\.");

        assertEquals(3, parts.length);

        byte[] signature =
                Base64.getUrlDecoder()
                        .decode(parts[2]);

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

        assertRejectedWithdrawal(
                offerId,
                tamperedToken,
                401
        );
    }

    // ==========================================
    // TESTS 11-13: MALFORMED TOKENS
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "invalid-token",
            "abc.def.ghi",
            "not.a.valid.jwt"
    })
    void malformedBearerTokenIsRejected(
            String token)
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                offerId,
                token,
                401
        );
    }

    // ==========================================
    // TEST 14: MISSING BEARER TOKEN
    // ==========================================

    @Test
    void missingBearerTokenIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        assertRejectedWithdrawal(
                offerId,
                null,
                401
        );
    }

    // ==========================================
    // TEST 15: DATABASE ROLE IS AUTHORITATIVE
    // ==========================================

    @Test
    void signedAdminClaimCannotOverrideBorrowerRole()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                borrower.getId(),
                "ADMIN",
                issuer,
                now,
                now.plusSeconds(600)
        );

        assertRejectedWithdrawal(
                offerId,
                token,
                403
        );
    }

    // ==========================================
    // TEST 16: NONEXISTENT STAFF ACCOUNT
    // ==========================================

    @Test
    void validTokenForUnknownStaffIsRejected()
            throws Exception {

        UUID offerId = createIssuedOffer();

        Instant now = Instant.now();

        String token = signToken(
                jwtEncoder,
                UUID.randomUUID(),
                "ADMIN",
                issuer,
                now,
                now.plusSeconds(600)
        );

        assertRejectedWithdrawal(
                offerId,
                token,
                403
        );
    }

    // ==========================================
    // SUCCESSFUL WITHDRAWAL VERIFICATION
    // ==========================================

    private void assertSuccessfulWithdrawal(
            UUID offerId,
            String token,
            UUID expectedActor)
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

        mockMvc.perform(
                post(
                        WITHDRAW_ENDPOINT,
                        offerId
                )
                .header(
                        HttpHeaders.AUTHORIZATION,
                        bearer(token)
                )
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
        );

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
                0L,
                auditCount(offerId, "ACCEPTED")
        );

        UUID actor = jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = 'WITHDRAWN'
                """,
                UUID.class,
                offerId
        );

        assertEquals(
                expectedActor,
                actor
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
            UUID offerId,
            String token,
            int expectedStatus)
            throws Exception {

        OfferSnapshot original =
                readSnapshot(offerId);

        long originalActiveOffers =
                activeOfferCount();

        assertEquals(
                "ISSUED",
                original.status()
        );

        if (token == null) {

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
                    .header(
                            HttpHeaders.AUTHORIZATION,
                            bearer(token)
                    )
            )
            .andExpect(
                    status().is(expectedStatus)
            );
        }

        // No unauthorized state modifications.

        assertEquals(
                original,
                readSnapshot(offerId)
        );

        assertEquals(
                "ISSUED",
                readStatus(offerId)
        );

        assertEquals(
                0L,
                auditCount(offerId, "WITHDRAWN")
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

        assertEquals(
                TENURE,
                readSchedule(offerId).size()
        );

        assertEquals(
                originalActiveOffers,
                activeOfferCount()
        );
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
                JwtEncoderParameters.from(
                        header,
                        claims
                )
        ).getTokenValue();
    }

    private JwtEncoder createForeignEncoder() {

        byte[] randomKey =
                new byte[32];

        new SecureRandom()
                .nextBytes(randomKey);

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
    // COMPLETE DATABASE SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            Map<String, Object> contract,
            List<Map<String, Object>> schedule,
            List<Map<String, Object>> audits,
            String applicationStatus) {
    }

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
    // OFFER FIXTURES
    // ==========================================

    private UUID createDraft() {

        LoanOffer draft =
                offerService.createDraft(
                        admin.getId(),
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
                        operations.getId(),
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

    private UserAccount createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user =
                new UserAccount(id);

        user.setEmail(
                "withdrawal-jwt-security-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash(
                "test-password-hash"
        );

        user.setRole(role);

        user.setStatus("ACTIVE");

        return userRepository.saveAndFlush(user);
    }

    // ==========================================
    // APPLICATION FIXTURE
    // ==========================================

    private UUID createApplication() {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(
                borrower.getId()
        );

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Withdrawal JWT security verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }
}
