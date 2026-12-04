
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
class LoanOfferRepaymentBoundaryTests {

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

        // Ensure these tests never target the main database.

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
                "boundary-" + borrowerId + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(PRINCIPAL);
        application.setRequestedTenureMonths(12);
        application.setPurpose("Installment boundary verification");
        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Create an offer without a repayment schedule
        // so individual database constraints can be tested.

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

    // TEST 1: Valid first installment.

    @Test
    void shouldAllowValidFirstInstallment() {

        insertInstallment(
                1,
                "100000.00",
                "8000.00",
                "1000.00",
                "92000.00"
        );

        assertEquals(1L, installmentCount());
    }

    // TEST 2: Valid final installment boundary.

    @Test
    void shouldAllowValidFinalInstallment() {

        insertInstallment(
                12,
                "8000.00",
                "8000.00",
                "80.00",
                "0.00"
        );

        assertEquals(1L, installmentCount());
    }

    // TEST 3: Installment number below one.

    @Test
    void shouldRejectInstallmentNumberZero() {

        assertRejected(
                0,
                "100000.00",
                "8000.00",
                "1000.00",
                "92000.00",
                "exceeds contractual tenure"
        );
    }

    // TEST 4: Installment number above tenure.

    @Test
    void shouldRejectInstallmentBeyondTenure() {

        assertRejected(
                13,
                "8000.00",
                "8000.00",
                "80.00",
                "0.00",
                "exceeds contractual tenure"
        );
    }

    // TEST 5: Opening balance above original principal.

    @Test
    void shouldRejectOpeningBalanceAbovePrincipal() {

        assertRejected(
                2,
                "110000.00",
                "8000.00",
                "1100.00",
                "102000.00",
                "Opening balance exceeds contractual principal"
        );
    }

    // TEST 6: Incorrect initial opening balance.

    @Test
    void shouldRejectIncorrectFirstOpeningBalance() {

        assertRejected(
                1,
                "90000.00",
                "8000.00",
                "900.00",
                "82000.00",
                "First installment opening balance must equal contractual principal"
        );
    }

    // TEST 7: Final installment leaves outstanding balance.

    @Test
    void shouldRejectNonZeroFinalClosingBalance() {

        assertRejected(
                12,
                "10000.00",
                "8000.00",
                "100.00",
                "2000.00",
                "Final installment closing balance must be zero"
        );
    }

    // TEST 8: Premature principal settlement.

    @Test
    void shouldRejectPrematureZeroClosingBalance() {

        assertRejected(
                6,
                "8000.00",
                "8000.00",
                "80.00",
                "0.00",
                "Non-final installment must retain a positive closing balance"
        );
    }

    private void insertInstallment(
            int number,
            String opening,
            String principal,
            String interest,
            String closing) {

        BigDecimal principalAmount =
                new BigDecimal(principal);

        BigDecimal interestAmount =
                new BigDecimal(interest);

        int inserted = jdbcTemplate.update(
                INSERT_SQL,
                UUID.randomUUID(),
                offerId,
                number,
                new BigDecimal(opening),
                principalAmount.add(interestAmount),
                principalAmount,
                interestAmount,
                new BigDecimal(closing)
        );

        assertEquals(1, inserted);
    }

    private void assertRejected(
            int number,
            String opening,
            String principal,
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

                            BigDecimal principalAmount =
                                    new BigDecimal(principal);

                            BigDecimal interestAmount =
                                    new BigDecimal(interest);

                            statement.setObject(
                                    1, UUID.randomUUID());

                            statement.setObject(2, offerId);
                            statement.setInt(3, number);

                            statement.setBigDecimal(
                                    4, new BigDecimal(opening));

                            statement.setBigDecimal(
                                    5,
                                    principalAmount.add(
                                            interestAmount));

                            statement.setBigDecimal(
                                    6, principalAmount);

                            statement.setBigDecimal(
                                    7, interestAmount);

                            statement.setBigDecimal(
                                    8, new BigDecimal(closing));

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
                                    "BOUNDARY REJECTION VERIFIED: "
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
