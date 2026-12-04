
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
class LoanOfferRepaymentContinuityTests {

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
                "continuity-" + borrowerId + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(PRINCIPAL);
        application.setRequestedTenureMonths(12);
        application.setPurpose("Balance continuity verification");
        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                PRINCIPAL,
                new BigDecimal("12.0000"),
                12,
                new BigDecimal("6618.53"),
                new BigDecimal("106618.53"),
                "DRAFT"
        );

        offerRepository.saveAndFlush(offer);

        assertEquals(0L, installmentCount());
    }

    // TEST 1: Valid sequential insertion.

    @Test
    void shouldAllowValidSequentialInstallments() {

        insert(1, "100000.00", "92000.00");
        insert(2, "92000.00", "84000.00");
        insert(3, "84000.00", "76000.00");

        assertEquals(3L, installmentCount());
    }

    // TEST 2: Valid reverse-order insertion.

    @Test
    void shouldAllowValidReverseOrderInsertion() {

        insert(3, "84000.00", "76000.00");
        insert(2, "92000.00", "84000.00");
        insert(1, "100000.00", "92000.00");

        assertEquals(3L, installmentCount());
    }

    // TEST 3: Incorrect opening balance.

    @Test
    void shouldRejectMismatchWithPreviousInstallment() {

        insert(1, "100000.00", "92000.00");

        assertRejected(
                2,
                "95000.00",
                "87000.00",
                "does not match previous installment closing balance"
        );

        assertEquals(1L, installmentCount());
    }

    // TEST 4: Incorrect closing balance.

    @Test
    void shouldRejectMismatchWithNextInstallment() {

        insert(2, "92000.00", "84000.00");

        assertRejected(
                1,
                "100000.00",
                "93000.00",
                "does not match next installment opening balance"
        );

        assertEquals(1L, installmentCount());
    }

    // TEST 5: Fill a missing middle installment.

    @Test
    void shouldAllowValidMiddleInstallment() {

        insert(1, "100000.00", "92000.00");
        insert(3, "84000.00", "76000.00");

        insert(2, "92000.00", "84000.00");

        assertEquals(3L, installmentCount());
    }

    // TEST 6: Middle installment violates previous balance.

    @Test
    void shouldRejectMiddleInstallmentPreviousMismatch() {

        insert(1, "100000.00", "92000.00");
        insert(3, "84000.00", "76000.00");

        assertRejected(
                2,
                "93000.00",
                "84000.00",
                "does not match previous installment closing balance"
        );

        assertEquals(2L, installmentCount());
    }

    // TEST 7: Middle installment violates next balance.

    @Test
    void shouldRejectMiddleInstallmentNextMismatch() {

        insert(1, "100000.00", "92000.00");
        insert(3, "84000.00", "76000.00");

        assertRejected(
                2,
                "92000.00",
                "85000.00",
                "does not match next installment opening balance"
        );

        assertEquals(2L, installmentCount());
    }

    // TEST 8: Reject invalid insertion without damaging
    // existing rows, then accept a corrected installment.

    @Test
    void shouldAllowCorrectedInsertAfterRejection() {

        insert(1, "100000.00", "92000.00");

        assertRejected(
                2,
                "95000.00",
                "87000.00",
                "does not match previous installment closing balance"
        );

        insert(2, "92000.00", "84000.00");

        assertEquals(2L, installmentCount());

        BigDecimal firstClosing =
                jdbcTemplate.queryForObject(
                        """
                        SELECT closing_balance
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                          AND installment_number = 1
                        """,
                        BigDecimal.class,
                        offerId
                );

        BigDecimal secondOpening =
                jdbcTemplate.queryForObject(
                        """
                        SELECT opening_balance
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                          AND installment_number = 2
                        """,
                        BigDecimal.class,
                        offerId
                );

        assertNotNull(firstClosing);
        assertNotNull(secondOpening);

        assertEquals(
                0,
                firstClosing.compareTo(secondOpening)
        );
    }

    private void insert(
            int number,
            String opening,
            String closing) {

        BigDecimal openingBalance =
                new BigDecimal(opening);

        BigDecimal closingBalance =
                new BigDecimal(closing);

        BigDecimal principal =
                openingBalance.subtract(closingBalance);

        BigDecimal interest =
                new BigDecimal("100.00");

        int inserted = jdbcTemplate.update(
                INSERT_SQL,
                UUID.randomUUID(),
                offerId,
                number,
                openingBalance,
                principal.add(interest),
                principal,
                interest,
                closingBalance
        );

        assertEquals(1, inserted);
    }

    private void assertRejected(
            int number,
            String opening,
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

                            BigDecimal interest =
                                    new BigDecimal("100.00");

                            statement.setObject(
                                    1, UUID.randomUUID());

                            statement.setObject(2, offerId);
                            statement.setInt(3, number);

                            statement.setBigDecimal(
                                    4, openingBalance);

                            statement.setBigDecimal(
                                    5, principal.add(interest));

                            statement.setBigDecimal(
                                    6, principal);

                            statement.setBigDecimal(
                                    7, interest);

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
                                    "CONTINUITY REJECTION VERIFIED: "
                                            + expectedMessage);
                        }

                    } finally {

                        connection.rollback(savepoint);
                        connection.releaseSavepoint(savepoint);
                    }

                    return null;
                }
        );

        assertEquals(
                before,
                installmentCount(),
                "Rejected installment must not be persisted"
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
}
