
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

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
class LoanOfferRepaymentAggregateIntegrityTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    private UUID offerId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final String INSERT_SQL = """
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

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();

        offerId = UUID.randomUUID();

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "aggregate-" + borrowerId + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(PRINCIPAL);
        application.setRequestedTenureMonths(12);
        application.setPurpose(
                "Aggregate financial integrity verification");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                PRINCIPAL,
                new BigDecimal("12.0000"),
                12,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                "DRAFT"
        );

        offerRepository.saveAndFlush(offer);

        assertEquals(0L, installmentCount());
    }

    // TEST 1: Temporarily incomplete schedules are allowed.

    @Test
    void shouldAllowIncompleteSchedule() {

        insertFirstElevenInstallments();

        assertEquals(11L, installmentCount());

        assertMoneyEquals(
                new BigDecimal("88000.00"),
                sumPrincipal()
        );
    }

    // TEST 2: A financially reconciled complete
    // schedule must be accepted.

    @Test
    void shouldAllowFinanciallyReconciledSchedule() {

        insertFirstElevenInstallments();

        insert(
                12,
                "12000.00",
                "618.53",
                "0.00"
        );

        assertCompleteFinancialIntegrity();
    }

    // TEST 3: Excessive aggregate interest must be rejected.

    @Test
    void shouldRejectExcessiveTotalInterest() {

        insertFirstElevenInstallments();

        assertRejected(
                12,
                "12000.00",
                "700.00",
                "0.00",
                "Repayment schedule interest mismatch"
        );

        assertEquals(11L, installmentCount());
    }

    // TEST 4: Insufficient aggregate interest must be rejected.

    @Test
    void shouldRejectInsufficientTotalInterest() {

        insertFirstElevenInstallments();

        assertRejected(
                12,
                "12000.00",
                "500.00",
                "0.00",
                "Repayment schedule interest mismatch"
        );

        assertEquals(11L, installmentCount());
    }

    // TEST 5: Even a one-paisa mismatch must be rejected.

    @Test
    void shouldRejectOnePaisaFinancialMismatch() {

        insertFirstElevenInstallments();

        assertRejected(
                12,
                "12000.00",
                "618.54",
                "0.00",
                "Repayment schedule interest mismatch"
        );

        assertEquals(11L, installmentCount());
    }

    // TEST 6: Rejection must preserve existing installments.

    @Test
    void shouldPreserveExistingFinancialTotalsAfterRejection() {

        insertFirstElevenInstallments();

        BigDecimal originalPrincipal = sumPrincipal();
        BigDecimal originalInterest = sumInterest();
        BigDecimal originalRepayment = sumRepayment();

        assertRejected(
                12,
                "12000.00",
                "1000.00",
                "0.00",
                "Repayment schedule interest mismatch"
        );

        assertEquals(11L, installmentCount());

        assertMoneyEquals(
                originalPrincipal,
                sumPrincipal()
        );

        assertMoneyEquals(
                originalInterest,
                sumInterest()
        );

        assertMoneyEquals(
                originalRepayment,
                sumRepayment()
        );
    }

    // TEST 7: A corrected installment can complete
    // the schedule after a rejected insertion.

    @Test
    void shouldAllowCorrectedFinalInstallment() {

        insertFirstElevenInstallments();

        assertRejected(
                12,
                "12000.00",
                "618.52",
                "0.00",
                "Repayment schedule interest mismatch"
        );

        insert(
                12,
                "12000.00",
                "618.53",
                "0.00"
        );

        assertCompleteFinancialIntegrity();
    }

    // TEST 8: Aggregate validation must also work
    // when installments are inserted in reverse order.

    @Test
    void shouldValidateCompleteScheduleInReverseOrder() {

        insert(
                12,
                "12000.00",
                "618.53",
                "0.00"
        );

        for (int number = 11; number >= 1; number--) {

            BigDecimal opening =
                    PRINCIPAL.subtract(
                            new BigDecimal("8000.00")
                                    .multiply(
                                            BigDecimal.valueOf(number - 1))
                    );

            BigDecimal closing =
                    opening.subtract(
                            new BigDecimal("8000.00"));

            insert(
                    number,
                    opening.toPlainString(),
                    number == 1 ? "500.00" : "550.00",
                    closing.toPlainString()
            );
        }

        assertCompleteFinancialIntegrity();
    }

    private void insertFirstElevenInstallments() {

        BigDecimal opening = PRINCIPAL;

        for (int number = 1; number <= 11; number++) {

            BigDecimal closing =
                    opening.subtract(
                            new BigDecimal("8000.00"));

            insert(
                    number,
                    opening.toPlainString(),
                    number == 1 ? "500.00" : "550.00",
                    closing.toPlainString()
            );

            opening = closing;
        }

        assertEquals(11L, installmentCount());

        assertMoneyEquals(
                new BigDecimal("6000.00"),
                sumInterest()
        );
    }

    private void insert(
            int number,
            String opening,
            String interest,
            String closing) {

        BigDecimal openingBalance =
                new BigDecimal(opening);

        BigDecimal closingBalance =
                new BigDecimal(closing);

        BigDecimal principal =
                openingBalance.subtract(closingBalance);

        BigDecimal interestAmount =
                new BigDecimal(interest);

        int inserted = jdbcTemplate.update(
                INSERT_SQL,
                UUID.randomUUID(),
                offerId,
                number,
                openingBalance,
                principal.add(interestAmount),
                principal,
                interestAmount,
                closingBalance
        );

        assertEquals(1, inserted);
    }

    private void assertRejected(
            int number,
            String opening,
            String interest,
            String closing,
            String expectedMessage) {

        long before = installmentCount();

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        try (PreparedStatement statement =
                                     connection.prepareStatement(
                                             INSERT_SQL)) {

                            BigDecimal openingBalance =
                                    new BigDecimal(opening);

                            BigDecimal closingBalance =
                                    new BigDecimal(closing);

                            BigDecimal principal =
                                    openingBalance.subtract(
                                            closingBalance);

                            BigDecimal interestAmount =
                                    new BigDecimal(interest);

                            statement.setObject(
                                    1, UUID.randomUUID());

                            statement.setObject(2, offerId);
                            statement.setInt(3, number);

                            statement.setBigDecimal(
                                    4, openingBalance);

                            statement.setBigDecimal(
                                    5,
                                    principal.add(interestAmount));

                            statement.setBigDecimal(
                                    6, principal);

                            statement.setBigDecimal(
                                    7, interestAmount);

                            statement.setBigDecimal(
                                    8, closingBalance);

                            SQLException exception =
                                    assertThrows(
                                            SQLException.class,
                                            () -> statement.executeUpdate()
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
                                    "AGGREGATE REJECTION VERIFIED: "
                                            + exception.getMessage());

                        }

                    } finally {

                        connection.rollback(savepoint);
                        connection.releaseSavepoint(savepoint);
                    }

                    return null;
                }
        );

        assertEquals(before, installmentCount());
    }

    private void assertCompleteFinancialIntegrity() {

        assertEquals(12L, installmentCount());

        assertMoneyEquals(
                PRINCIPAL,
                sumPrincipal()
        );

        assertMoneyEquals(
                TOTAL_INTEREST,
                sumInterest()
        );

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                sumRepayment()
        );

        BigDecimal finalClosing =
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
                finalClosing
        );

        System.out.println();
        System.out.println(
                "=== AGGREGATE FINANCIAL INTEGRITY VERIFIED ===");

        System.out.println(
                "Installments: " + installmentCount());

        System.out.println(
                "Total principal: " + sumPrincipal());

        System.out.println(
                "Total interest: " + sumInterest());

        System.out.println(
                "Total repayment: " + sumRepayment());

        System.out.println(
                "Final closing balance: " + finalClosing);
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

    private BigDecimal sumPrincipal() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(principal_amount), 0)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                BigDecimal.class,
                offerId
        );
    }

    private BigDecimal sumInterest() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(interest_amount), 0)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                BigDecimal.class,
                offerId
        );
    }

    private BigDecimal sumRepayment() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(installment_amount), 0)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                BigDecimal.class,
                offerId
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
