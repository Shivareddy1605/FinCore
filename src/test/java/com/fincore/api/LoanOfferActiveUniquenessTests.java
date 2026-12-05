
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferActiveUniquenessTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID staffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    private static final String INDEX_NAME =
            "uq_loan_offers_single_active_offer";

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
    // TEST 1: VERIFY DATABASE INDEX EXISTS
    // ==========================================

    @Test
    void singleActiveOfferUniqueIndexMustExist() {

        Boolean validIndex =
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            i.indisunique
                            AND i.indisvalid
                            AND i.indisready
                            AND i.indpred IS NOT NULL
                        FROM pg_index i
                        JOIN pg_class c
                            ON c.oid = i.indexrelid
                        JOIN pg_namespace n
                            ON n.oid = c.relnamespace
                        WHERE c.relname = ?
                          AND n.nspname = 'public'
                          AND i.indrelid =
                              'public.loan_offers'::regclass
                        """,
                        Boolean.class,
                        INDEX_NAME
                );

        assertEquals(
                Boolean.TRUE,
                validIndex
        );
    }

    // ==========================================
    // TEST 2: MULTIPLE DRAFTS ARE ALLOWED
    // ==========================================

    @Test
    void multipleDraftOffersAreAllowed() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        LoanOffer third = createDraft(applicationId);

        assertEquals(
                "DRAFT",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(third.getId())
        );

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        assertEquals(1, first.getVersion());

        assertEquals(2, second.getVersion());

        assertEquals(3, third.getVersion());
    }

    // ==========================================
    // TEST 3: ONE ISSUED + ONE DRAFT
    // ==========================================

    @Test
    void issuedOfferCanCoexistWithDraftOffer() {

        LoanOffer first = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        LoanOffer second = createDraft(applicationId);

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );
    }

    // ==========================================
    // TEST 4: TWO ISSUED OFFERS ARE REJECTED
    // ==========================================

    @Test
    void databaseRejectsSecondIssuedOffer() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());
    }

    // ==========================================
    // TEST 5: ACCEPTED OFFER BLOCKS NEW ISSUANCE
    // ==========================================

    @Test
    void acceptedOfferBlocksAnotherIssuedOffer() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(first.getId(), "ACCEPTED");

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "ACCEPTED",
                getStatus(first.getId())
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());
    }

    // ==========================================
    // TEST 6: VALID ACCEPTANCE REMAINS POSSIBLE
    // ==========================================

    @Test
    void issuedOfferCanBecomeAccepted() {

        LoanOffer offer = createDraft(applicationId);

        updateStatus(offer.getId(), "ISSUED");

        updateStatus(offer.getId(), "ACCEPTED");

        assertEquals(
                "ACCEPTED",
                getStatus(offer.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(offer.getId());
    }

    // ==========================================
    // TEST 7: EXPIRED OFFER RELEASES ACTIVE SLOT
    // ==========================================

    @Test
    void expiredOfferAllowsAnotherVersionToBeIssued() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(first.getId(), "EXPIRED");

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "EXPIRED",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );
    }

    // ==========================================
    // TEST 8: WITHDRAWN OFFER RELEASES ACTIVE SLOT
    // ==========================================

    @Test
    void withdrawnOfferAllowsAnotherVersionToBeIssued() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(first.getId(), "WITHDRAWN");

        assertEquals(
                0L,
                activeOfferCount(applicationId)
        );

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "WITHDRAWN",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );
    }

    // ==========================================
    // TEST 9: DIFFERENT APPLICATIONS ARE INDEPENDENT
    // ==========================================

    @Test
    void differentApplicationsCanEachHaveIssuedOffer() {

        UUID secondApplicationId =
                createApplication();

        LoanOffer first =
                createDraft(applicationId);

        LoanOffer second =
                createDraft(secondApplicationId);

        updateStatus(first.getId(), "ISSUED");

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "ISSUED",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertEquals(
                1L,
                activeOfferCount(secondApplicationId)
        );
    }

    // ==========================================
    // TEST 10: RECOVERY AFTER REJECTED ISSUANCE
    // ==========================================

    @Test
    void rejectedIssuanceCanSucceedAfterWithdrawal() {

        LoanOffer first = createDraft(applicationId);

        LoanOffer second = createDraft(applicationId);

        updateStatus(first.getId(), "ISSUED");

        assertUniqueViolation(
                second.getId(),
                "ISSUED"
        );

        assertEquals(
                "DRAFT",
                getStatus(second.getId())
        );

        updateStatus(first.getId(), "WITHDRAWN");

        updateStatus(second.getId(), "ISSUED");

        assertEquals(
                "WITHDRAWN",
                getStatus(first.getId())
        );

        assertEquals(
                "ISSUED",
                getStatus(second.getId())
        );

        assertEquals(
                1L,
                activeOfferCount(applicationId)
        );

        assertSchedulePreserved(first.getId());

        assertSchedulePreserved(second.getId());

        System.out.println();

        System.out.println(
                "=== SINGLE ACTIVE OFFER VERIFIED ==="
        );

        System.out.println(
                "Duplicate issuance: REJECTED"
        );

        System.out.println(
                "SQLSTATE: 23505"
        );

        System.out.println(
                "Previous offer: WITHDRAWN"
        );

        System.out.println(
                "Replacement offer: ISSUED"
        );

        System.out.println(
                "Active offers: 1"
        );

        System.out.println(
                "Repayment schedules: PRESERVED"
        );

        System.out.println(
                "===================================="
        );
    }

    // ==========================================
    // DIRECT DATABASE OPERATIONS
    // ==========================================

    private void updateStatus(
            UUID offerId,
            String status) {

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = ?
                WHERE id = ?
                """,
                status,
                offerId
        );

        assertEquals(1, updated);
    }

    private void assertUniqueViolation(
            UUID offerId,
            String targetStatus) {

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        SQLException exception =
                                assertThrows(
                                        SQLException.class,
                                        () -> {

                                            try (
                                                PreparedStatement statement =
                                                        connection.prepareStatement(
                                                                """
                                                                UPDATE loan_offers
                                                                SET status = ?
                                                                WHERE id = ?
                                                                """
                                                        )
                                            ) {

                                                statement.setString(
                                                        1,
                                                        targetStatus
                                                );

                                                statement.setObject(
                                                        2,
                                                        offerId
                                                );

                                                statement.executeUpdate();
                                            }
                                        }
                                );

                        assertEquals(
                                "23505",
                                exception.getSQLState()
                        );

                        assertTrue(
                                exception.getMessage()
                                        .contains(INDEX_NAME)
                        );

                        System.out.println(
                                "UNIQUENESS VERIFIED: "
                                        + exception.getSQLState()
                                        + " - "
                                        + INDEX_NAME
                        );

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint
                        );
                    }

                    return null;
                }
        );
    }

    private String getStatus(UUID offerId) {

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

    private long activeOfferCount(
            UUID targetApplicationId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offers
                WHERE application_id = ?
                  AND status IN ('ISSUED', 'ACCEPTED')
                """,
                Long.class,
                targetApplicationId
        );

        assertNotNull(count);

        return count;
    }

    private void assertSchedulePreserved(
            UUID offerId) {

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

        assertEquals(
                (long) TENURE,
                count.longValue()
        );

        BigDecimal principal =
                jdbcTemplate.queryForObject(
                        """
                        SELECT SUM(principal_amount)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        assertNotNull(principal);

        assertEquals(
                0,
                PRINCIPAL.compareTo(principal)
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "active-offer-uniqueness-"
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
                "Active offer uniqueness verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft(
            UUID targetApplicationId) {

        return offerService.createDraft(
                staffId,
                targetApplicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }
}
