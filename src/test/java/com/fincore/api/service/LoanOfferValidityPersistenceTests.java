
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferValidityPersistenceTests {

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

    private UUID applicationId;
    private UUID borrowerId;
    private UUID staffId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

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

        staffId = createUser("OPERATIONS");

        applicationId = createApplication();
    }

    // ==========================================
    // TEST 1: DRAFT HAS NO VALIDITY TIMESTAMPS
    // ==========================================

    @Test
    void draftDoesNotHaveValidityTimestamps() {

        LoanOffer draft = createDraft();

        assertNull(draft.getIssuedAt());

        assertNull(draft.getExpiresAt());

        ValiditySnapshot stored =
                readSnapshot(draft.getId());

        assertEquals("DRAFT", stored.status());

        assertNotNull(stored.createdAt());

        assertNull(stored.issuedAt());

        assertNull(stored.expiresAt());
    }

    // ==========================================
    // TEST 2: ISSUANCE PERSISTS BOTH TIMESTAMPS
    // ==========================================

    @Test
    void issuancePersistsBothValidityTimestamps() {

        LoanOffer draft = createDraft();

        LoanOffer issued = offerService.issueOffer(
                staffId,
                draft.getId()
        );

        assertNotNull(issued.getIssuedAt());

        assertNotNull(issued.getExpiresAt());

        ValiditySnapshot stored =
                readSnapshot(draft.getId());

        assertEquals("ISSUED", stored.status());

        assertNotNull(stored.issuedAt());

        assertNotNull(stored.expiresAt());

        assertEquals(
                issued.getIssuedAt().toInstant(),
                stored.issuedAt().toInstant()
        );

        assertEquals(
                issued.getExpiresAt().toInstant(),
                stored.expiresAt().toInstant()
        );

        assertEquals(
                1L,
                auditCount(draft.getId(), "ISSUED")
        );
    }

    // ==========================================
    // TEST 3: CONFIGURED VALIDITY DURATION
    // ==========================================

    @Test
    void persistedDeadlineMatchesConfiguredValidity() {

        LoanOffer issued = createIssuedOffer();

        ValiditySnapshot stored =
                readSnapshot(issued.getId());

        assertEquals(
                Duration.ofDays(
                        validityPolicy.getValidityDays()
                ),
                Duration.between(
                        stored.issuedAt(),
                        stored.expiresAt()
                )
        );
    }

    // ==========================================
    // TEST 4: TIMESTAMP CHRONOLOGY
    // ==========================================

    @Test
    void issuanceAndExpirationChronologyIsValid() {

        LoanOffer issued = createIssuedOffer();

        ValiditySnapshot stored =
                readSnapshot(issued.getId());

        assertFalse(
                stored.issuedAt()
                        .isBefore(stored.createdAt())
        );

        assertTrue(
                stored.expiresAt()
                        .isAfter(stored.issuedAt())
        );
    }

    // ==========================================
    // TEST 5: DATABASE CLOCK VERIFICATION
    // ==========================================

    @Test
    void issuanceTimestampUsesDatabaseWallClock() {

        LoanOffer draft = createDraft();

        OffsetDateTime before =
                currentDatabaseTime();

        offerService.issueOffer(
                staffId,
                draft.getId()
        );

        OffsetDateTime after =
                currentDatabaseTime();

        ValiditySnapshot stored =
                readSnapshot(draft.getId());

        assertFalse(
                stored.issuedAt().isBefore(before)
        );

        assertFalse(
                stored.issuedAt().isAfter(after)
        );
    }

    // ==========================================
    // TEST 6: CREATION TIMESTAMP PRESERVATION
    // ==========================================

    @Test
    void issuanceDoesNotChangeCreationTimestamp() {

        LoanOffer draft = createDraft();

        ValiditySnapshot before =
                readSnapshot(draft.getId());

        offerService.issueOffer(
                staffId,
                draft.getId()
        );

        ValiditySnapshot after =
                readSnapshot(draft.getId());

        assertEquals(
                before.createdAt().toInstant(),
                after.createdAt().toInstant()
        );
    }

    // ==========================================
    // TEST 7: DUPLICATE ISSUANCE
    // ==========================================

    @Test
    void duplicateIssuanceCannotChangeValidity() {

        LoanOffer issued = createIssuedOffer();

        ValiditySnapshot before =
                readSnapshot(issued.getId());

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.issueOffer(
                                staffId,
                                issued.getId()
                        )
                );

        assertEquals(
                409,
                exception.getStatusCode().value()
        );

        ValiditySnapshot after =
                readSnapshot(issued.getId());

        assertEquals(before, after);

        assertEquals(
                1L,
                auditCount(issued.getId(), "ISSUED")
        );
    }

    // ==========================================
    // TEST 8: ACCEPTANCE PRESERVES VALIDITY
    // ==========================================

    @Test
    void acceptancePreservesOriginalValidityTimestamps() {

        LoanOffer issued = createIssuedOffer();

        ValiditySnapshot before =
                readSnapshot(issued.getId());

        offerService.acceptOffer(
                borrowerId,
                issued.getId()
        );

        ValiditySnapshot after =
                readSnapshot(issued.getId());

        assertEquals("ACCEPTED", after.status());

        assertEquals(
                before.createdAt(),
                after.createdAt()
        );

        assertEquals(
                before.issuedAt(),
                after.issuedAt()
        );

        assertEquals(
                before.expiresAt(),
                after.expiresAt()
        );

        assertEquals(
                1L,
                auditCount(issued.getId(), "ACCEPTED")
        );
    }

    // ==========================================
    // TEST 9: CONFLICTING OFFER REMAINS UNDATED
    // ==========================================

    @Test
    void conflictingIssuanceLeavesSecondDraftUnchanged() {

        LoanOffer firstDraft = createDraft();

        LoanOffer secondDraft = createDraft();

        offerService.issueOffer(
                staffId,
                firstDraft.getId()
        );

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.issueOffer(
                                staffId,
                                secondDraft.getId()
                        )
                );

        assertEquals(
                409,
                exception.getStatusCode().value()
        );

        ValiditySnapshot stored =
                readSnapshot(secondDraft.getId());

        assertEquals("DRAFT", stored.status());

        assertNull(stored.issuedAt());

        assertNull(stored.expiresAt());

        assertEquals(
                0L,
                auditCount(secondDraft.getId(), "ISSUED")
        );
    }

    // ==========================================
    // TEST 10: FINANCIAL INTEGRITY
    // ==========================================

    @Test
    void timestampAssignmentPreservesFinancialIntegrity() {

        LoanOffer draft = createDraft();

        LoanOffer issued = offerService.issueOffer(
                staffId,
                draft.getId()
        );

        assertEquals(
                0,
                draft.getPrincipalAmount().compareTo(
                        issued.getPrincipalAmount()
                )
        );

        assertEquals(
                0,
                draft.getAnnualInterestRate().compareTo(
                        issued.getAnnualInterestRate()
                )
        );

        assertEquals(
                draft.getTenureMonths(),
                issued.getTenureMonths()
        );

        assertEquals(
                0,
                draft.getTotalInterest().compareTo(
                        issued.getTotalInterest()
                )
        );

        assertEquals(
                0,
                draft.getTotalRepayment().compareTo(
                        issued.getTotalRepayment()
                )
        );

        Long installmentCount =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        Long.class,
                        issued.getId()
                );

        assertNotNull(installmentCount);

        assertEquals(
                12L,
                installmentCount.longValue()
        );

        BigDecimal principalTotal =
                jdbcTemplate.queryForObject(
                        """
                        SELECT SUM(principal_amount)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        BigDecimal.class,
                        issued.getId()
                );

        assertNotNull(principalTotal);

        assertEquals(
                0,
                PRINCIPAL.compareTo(principalTotal)
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "offer-validity-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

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
                "Loan offer validity persistence verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = createDraft();

        return offerService.issueOffer(
                staffId,
                draft.getId()
        );
    }

    // ==========================================
    // INDEPENDENT DATABASE VERIFICATION
    // ==========================================

    private record ValiditySnapshot(
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt
    ) {
    }

    private ValiditySnapshot readSnapshot(UUID offerId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT
                    status,
                    created_at,
                    issued_at,
                    expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                (rs, rowNum) -> new ValiditySnapshot(
                        rs.getString("status"),
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class
                        ),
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

    private OffsetDateTime currentDatabaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) -> rs.getObject(
                        1,
                        OffsetDateTime.class
                )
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
}
