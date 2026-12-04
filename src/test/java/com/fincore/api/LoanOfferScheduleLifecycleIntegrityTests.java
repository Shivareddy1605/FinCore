
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import com.fincore.api.service.LoanOfferScheduleBackfillService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferScheduleLifecycleIntegrityTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    private UUID applicationId;

    private UUID offerId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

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

        UUID borrowerId = UUID.randomUUID();

        applicationId = UUID.randomUUID();

        offerId = UUID.randomUUID();

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "schedule-lifecycle-"
                        + borrowerId
                        + "@example.com"
        );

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
                "Repayment schedule lifecycle verification");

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

        assertEquals("DRAFT", getStatus());

        assertEquals(0L, installmentCount());
    }

    // TEST 1: Direct insertion of an issued offer
    // must be rejected.

    @Test
    void shouldRejectDirectIssuedOfferCreation() {

        assertDirectCreationRejected("ISSUED");
    }

    // TEST 2: Direct insertion of an accepted offer
    // must be rejected.

    @Test
    void shouldRejectDirectAcceptedOfferCreation() {

        assertDirectCreationRejected("ACCEPTED");
    }

    // TEST 3: A draft without a repayment schedule
    // cannot be issued.

    @Test
    void shouldRejectIssuanceWithoutSchedule() {

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED'
                WHERE id = ?
                """,
                "Loan offer requires a complete repayment schedule",
                offerId
        );

        assertEquals("DRAFT", getStatus());

        assertEquals(0L, installmentCount());
    }

    // TEST 4: A partially populated schedule
    // cannot satisfy issuance requirements.

    @Test
    void shouldRejectIssuanceWithPartialSchedule() {

        insertFirstInstallment();

        assertEquals(1L, installmentCount());

        assertRejected(
                """
                UPDATE loan_offers
                SET status = 'ISSUED'
                WHERE id = ?
                """,
                "Loan offer requires a complete repayment schedule",
                offerId
        );

        assertEquals("DRAFT", getStatus());

        assertEquals(1L, installmentCount());
    }

    // TEST 5: A complete financially reconciled
    // repayment schedule permits issuance.

    @Test
    void shouldAllowIssuanceWithCompleteSchedule() {

        createCompleteSchedule();

        transitionTo("ISSUED");

        assertEquals("ISSUED", getStatus());

        assertCompleteFinancialIntegrity();
    }

    // TEST 6: Acceptance remains permitted when
    // the issued offer has a valid schedule.

    @Test
    void shouldAllowAcceptanceOfValidIssuedOffer() {

        createCompleteSchedule();

        transitionTo("ISSUED");

        transitionTo("ACCEPTED");

        assertEquals("ACCEPTED", getStatus());

        assertCompleteFinancialIntegrity();
    }

    // TEST 7: Draft financial terms can still change
    // before any schedule records have been created.

    @Test
    void shouldAllowDraftChangesBeforeScheduleCreation() {

        int updated = jdbcTemplate.update(
                """
                UPDATE loan_offers
                SET annual_interest_rate = 13.0000
                WHERE id = ?
                """,
                offerId
        );

        assertEquals(1, updated);

        assertMoneyEquals(
                new BigDecimal("13.0000"),
                getAnnualRate()
        );

        assertEquals("DRAFT", getStatus());

        assertEquals(0L, installmentCount());
    }

    // TEST 8: Financial terms become protected as
    // soon as the first schedule installment exists.

    @Test
    void shouldRejectDraftChangesWithPartialSchedule() {

        insertFirstInstallment();

        assertRejected(
                """
                UPDATE loan_offers
                SET annual_interest_rate = 15.0000
                WHERE id = ?
                """,
                "Loan offer terms cannot be modified after repayment schedule creation",
                offerId
        );

        assertMoneyEquals(
                ANNUAL_RATE,
                getAnnualRate()
        );

        assertEquals("DRAFT", getStatus());

        assertEquals(1L, installmentCount());
    }

    // TEST 9: Completed draft schedules must remain
    // consistent with their contractual financial terms.

    @Test
    void shouldRejectDraftChangesWithCompleteSchedule() {

        createCompleteSchedule();

        String expectedMessage =
                "Loan offer terms cannot be modified "
                        + "after repayment schedule creation";

        assertRejected(
                """
                UPDATE loan_offers
                SET principal_amount = 90000.00
                WHERE id = ?
                """,
                expectedMessage,
                offerId
        );

        assertRejected(
                """
                UPDATE loan_offers
                SET tenure_months = 24
                WHERE id = ?
                """,
                expectedMessage,
                offerId
        );

        assertRejected(
                """
                UPDATE loan_offers
                SET total_interest = 7000.00,
                    total_repayment = 107000.00
                WHERE id = ?
                """,
                expectedMessage,
                offerId
        );

        assertEquals("DRAFT", getStatus());

        assertCompleteFinancialIntegrity();
    }

    // TEST 10: An incomplete draft can still
    // be withdrawn without being issued.

    @Test
    void shouldAllowWithdrawalOfIncompleteDraft() {

        insertFirstInstallment();

        transitionTo("WITHDRAWN");

        assertEquals("WITHDRAWN", getStatus());

        assertEquals(1L, installmentCount());
    }

    private void assertDirectCreationRejected(
            String status) {

        UUID newOfferId = UUID.randomUUID();

        assertRejected(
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
                    status
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                "New loan offers must begin in DRAFT status",
                newOfferId,
                applicationId,
                2,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                status
        );

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offers
                WHERE id = ?
                """,
                Long.class,
                newOfferId
        );

        assertEquals(0L, count.longValue());
    }

    private void insertFirstInstallment() {

        int inserted = jdbcTemplate.update(
                """
                INSERT INTO loan_offer_repayment_schedule (
                    id,
                    offer_id,
                    installment_number,
                    opening_balance,
                    installment_amount,
                    principal_amount,
                    interest_amount,
                    closing_balance
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                offerId,
                1,
                PRINCIPAL,
                new BigDecimal("9000.00"),
                new BigDecimal("8000.00"),
                new BigDecimal("1000.00"),
                new BigDecimal("92000.00")
        );

        assertEquals(1, inserted);
    }

    private void createCompleteSchedule() {

        int inserted =
                backfillService.backfillOffer(offerId);

        assertEquals(TENURE, inserted);

        assertCompleteFinancialIntegrity();
    }

    private void transitionTo(String status) {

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

        assertEquals(status, getStatus());
    }

    private String getStatus() {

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

    private BigDecimal getAnnualRate() {

        return jdbcTemplate.queryForObject(
                """
                SELECT annual_interest_rate
                FROM loan_offers
                WHERE id = ?
                """,
                BigDecimal.class,
                offerId
        );
    }

    private long installmentCount() {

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

    private void assertCompleteFinancialIntegrity() {

        assertEquals(
                (long) TENURE,
                installmentCount()
        );

        jdbcTemplate.queryForObject(
                """
                SELECT
                    SUM(principal_amount) AS principal,
                    SUM(interest_amount) AS interest,
                    SUM(installment_amount) AS repayment
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                (rs, rowNum) -> {

                    assertMoneyEquals(
                            PRINCIPAL,
                            rs.getBigDecimal("principal")
                    );

                    assertMoneyEquals(
                            TOTAL_INTEREST,
                            rs.getBigDecimal("interest")
                    );

                    assertMoneyEquals(
                            TOTAL_REPAYMENT,
                            rs.getBigDecimal("repayment")
                    );

                    return Boolean.TRUE;
                },
                offerId
        );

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
                            rs.getBigDecimal("principal_amount")
                    );

                    assertMoneyEquals(
                            ANNUAL_RATE,
                            rs.getBigDecimal("annual_interest_rate")
                    );

                    assertEquals(
                            TENURE,
                            rs.getInt("tenure_months")
                    );

                    assertMoneyEquals(
                            TOTAL_INTEREST,
                            rs.getBigDecimal("total_interest")
                    );

                    assertMoneyEquals(
                            TOTAL_REPAYMENT,
                            rs.getBigDecimal("total_repayment")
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
                          AND installment_number = ?
                        """,
                        BigDecimal.class,
                        offerId,
                        TENURE
                );

        assertMoneyEquals(
                BigDecimal.ZERO,
                finalBalance
        );
    }

    private void assertRejected(
            String sql,
            String expectedMessage,
            Object... parameters) {

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        try (PreparedStatement statement =
                                     connection.prepareStatement(sql)) {

                            for (int i = 0;
                                 i < parameters.length;
                                 i++) {

                                statement.setObject(
                                        i + 1,
                                        parameters[i]
                                );
                            }

                            SQLException exception =
                                    assertThrows(
                                            SQLException.class,
                                            statement::executeUpdate
                                    );

                            assertEquals(
                                    "23514",
                                    exception.getSQLState()
                            );

                            assertTrue(
                                    exception.getMessage()
                                            .contains(expectedMessage),
                                    exception.getMessage()
                            );

                            System.out.println(
                                    "LIFECYCLE INTEGRITY VERIFIED: "
                                            + expectedMessage
                            );
                        }

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(savepoint);
                    }

                    return null;
                }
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
