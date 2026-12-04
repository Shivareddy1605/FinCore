
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferScheduleBackfillService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferImmutabilityTests {

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    // TEST 1: Issued financial terms must remain immutable.

    @Test
    void issuedOfferFinancialTermsCannotBeChanged() {

        UUID offerId = createIssuedOffer();

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET principal_amount = 90000.00
                WHERE id = ?
                """,
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET annual_interest_rate = 15.0000
                WHERE id = ?
                """,
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET tenure_months = 24
                WHERE id = ?
                """,
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertOriginalFinancialTerms(offerId);

        assertCompleteSchedule(offerId);

        assertEquals("ISSUED", getStatus(offerId));
    }

    // TEST 2: Issued offers cannot be deleted.

    @Test
    void issuedOfferCannotBeDeleted() {

        UUID offerId = createIssuedOffer();

        assertTriggerRejects(
                "DELETE FROM loan_offers WHERE id = ?",
                offerId,
                "Issued loan offers cannot be deleted"
        );

        Long remaining = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offers
                WHERE id = ?
                """,
                Long.class,
                offerId
        );

        assertNotNull(remaining);

        assertEquals(1L, remaining.longValue());

        assertCompleteSchedule(offerId);
    }

    // TEST 3: Invalid lifecycle transitions remain prohibited.

    @Test
    void invalidOfferStatusTransitionsAreRejected() {

        UUID offerId = createIssuedOffer();

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET status = 'DRAFT'
                WHERE id = ?
                """,
                offerId,
                "Invalid loan offer status transition"
        );

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET status = 'APPROVED'
                WHERE id = ?
                """,
                offerId,
                "Invalid loan offer status transition"
        );

        assertEquals("ISSUED", getStatus(offerId));

        assertCompleteSchedule(offerId);
    }

    // TEST 4: Financial terms cannot change during issuance.

    @Test
    void draftOfferTermsCannotChangeDuringIssuance() {

        UUID offerId = createDraftWithSchedule();

        assertTriggerRejects(
                """
                UPDATE loan_offers
                SET status = 'ISSUED',
                    principal_amount = 90000.00
                WHERE id = ?
                """,
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertEquals("DRAFT", getStatus(offerId));

        assertOriginalFinancialTerms(offerId);

        assertCompleteSchedule(offerId);

        // Valid issuance must remain permitted.

        issueOffer(offerId);

        assertEquals("ISSUED", getStatus(offerId));

        assertOriginalFinancialTerms(offerId);

        assertCompleteSchedule(offerId);
    }

    // Create a financially reconciled DRAFT fixture.

    private UUID createDraftWithSchedule() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "offer-immutability-"
                        + borrowerId
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");

        borrower.setRole("BORROWER");

        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Loan offer lifecycle protection verification");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                "DRAFT"
        );

        offerRepository.saveAndFlush(offer);

        // Reconstruct a financially valid repayment schedule.

        int inserted =
                backfillService.backfillOffer(offerId);

        assertEquals(TENURE, inserted);

        assertCompleteSchedule(offerId);

        assertOriginalFinancialTerms(offerId);

        assertEquals("DRAFT", getStatus(offerId));

        return offerId;
    }

    private UUID createIssuedOffer() {

        UUID offerId = createDraftWithSchedule();

        issueOffer(offerId);

        return offerId;
    }

    private void issueOffer(UUID offerId) {

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET status = 'ISSUED'
                WHERE id = ?
                  AND status = 'DRAFT'
                """,
                offerId
        );

        assertEquals(1, updated);

        assertEquals("ISSUED", getStatus(offerId));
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

    private void assertOriginalFinancialTerms(
            UUID offerId) {

        BigDecimal principal =
                jdbcTemplate.queryForObject(
                        """
                        SELECT principal_amount
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        BigDecimal rate =
                jdbcTemplate.queryForObject(
                        """
                        SELECT annual_interest_rate
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        Integer tenure =
                jdbcTemplate.queryForObject(
                        """
                        SELECT tenure_months
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        Integer.class,
                        offerId
                );

        BigDecimal interest =
                jdbcTemplate.queryForObject(
                        """
                        SELECT total_interest
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        BigDecimal repayment =
                jdbcTemplate.queryForObject(
                        """
                        SELECT total_repayment
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        assertMoneyEquals(PRINCIPAL, principal);

        assertMoneyEquals(ANNUAL_RATE, rate);

        assertNotNull(tenure);

        assertEquals(TENURE, tenure.intValue());

        assertMoneyEquals(TOTAL_INTEREST, interest);

        assertMoneyEquals(TOTAL_REPAYMENT, repayment);
    }

    private void assertCompleteSchedule(UUID offerId) {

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

        assertEquals((long) TENURE, count.longValue());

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

        BigDecimal interest =
                jdbcTemplate.queryForObject(
                        """
                        SELECT SUM(interest_amount)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        BigDecimal repayment =
                jdbcTemplate.queryForObject(
                        """
                        SELECT SUM(installment_amount)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        BigDecimal.class,
                        offerId
                );

        BigDecimal finalBalance =
                jdbcTemplate.queryForObject(
                        """
                        SELECT closing_balance
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                          AND installment_number = ?
                        """,
                        BigDecimal.class,
                        offerId,
                        TENURE
                );

        assertMoneyEquals(PRINCIPAL, principal);

        assertMoneyEquals(TOTAL_INTEREST, interest);

        assertMoneyEquals(TOTAL_REPAYMENT, repayment);

        assertMoneyEquals(BigDecimal.ZERO, finalBalance);
    }

    private void assertTriggerRejects(
            String sql,
            UUID offerId,
            String expectedMessage) {

        jdbcTemplate.execute((Connection connection) -> {

            Savepoint savepoint =
                    connection.setSavepoint();

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setObject(1, offerId);

                SQLException exception = assertThrows(
                        SQLException.class,
                        statement::executeUpdate
                );

                assertTrue(
                        exception.getMessage()
                                .contains(expectedMessage),

                        "Expected database trigger error: "
                                + expectedMessage
                                + ". Actual error: "
                                + exception.getMessage()
                );

                System.out.println(
                        "LIFECYCLE PROTECTION VERIFIED: "
                                + expectedMessage
                );

            } finally {

                connection.rollback(savepoint);

                connection.releaseSavepoint(savepoint);
            }

            return null;
        });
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
