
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
class LoanOfferRepaymentScheduleImmutabilityTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID offerId;
    private UUID installmentId;

    private BigDecimal originalOpeningBalance;
    private BigDecimal originalInstallmentAmount;
    private BigDecimal originalPrincipalAmount;
    private BigDecimal originalInterestAmount;
    private BigDecimal originalClosingBalance;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    @BeforeEach
    void setUp() {

        UUID staffId = UUID.randomUUID();
        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();

        // Create authorized staff account.

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "schedule-immutable-staff-"
                        + staffId
                        + "@example.com");

        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        userRepository.saveAndFlush(staff);

        // Create borrower account.

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "schedule-immutable-borrower-"
                        + borrowerId
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        // Create approved loan application.

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Repayment schedule immutability test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Create offer and persist repayment schedule.

        LoanOffer offer = offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );

        offerId = offer.getId();

        // Retrieve the first persisted installment.

        installmentId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                  AND installment_number = 1
                """,
                UUID.class,
                offerId
        );

        assertNotNull(installmentId);

        // Capture original financial values.

        originalOpeningBalance =
                readInstallmentMoney(
                        "opening_balance");

        originalInstallmentAmount =
                readInstallmentMoney(
                        "installment_amount");

        originalPrincipalAmount =
                readInstallmentMoney(
                        "principal_amount");

        originalInterestAmount =
                readInstallmentMoney(
                        "interest_amount");

        originalClosingBalance =
                readInstallmentMoney(
                        "closing_balance");
    }

    @Test
    void repaymentScheduleCanBeInserted() {

        // Offer creation must successfully persist
        // all required installments despite V13.

        assertScheduleCount(TENURE);

        assertNotNull(installmentId);

        assertOriginalInstallmentUnchanged();
    }

    @Test
    void repaymentScheduleCanBeRead() {

        assertScheduleCount(TENURE);

        assertOriginalInstallmentUnchanged();
    }

    @Test
    void repaymentInstallmentCannotBeUpdated() {

        // Attempt an update that would otherwise
        // satisfy the existing financial constraints.

        assertMutationRejected(
                """
                UPDATE loan_offer_repayment_schedule
                SET interest_amount = interest_amount + 1.00,
                    installment_amount = installment_amount + 1.00
                WHERE id = ?
                """,
                installmentId
        );

        assertOriginalInstallmentUnchanged();

        assertScheduleCount(TENURE);
    }

    @Test
    void repaymentInstallmentCannotBeDeleted() {

        assertMutationRejected(
                """
                DELETE FROM loan_offer_repayment_schedule
                WHERE id = ?
                """,
                installmentId
        );

        assertOriginalInstallmentUnchanged();

        assertScheduleCount(TENURE);
    }

    @Test
    void repaymentScheduleCannotBeTruncated() {

        assertMutationRejected(
                "TRUNCATE TABLE loan_offer_repayment_schedule, loan_demo_installment_payments"
        );

        assertOriginalInstallmentUnchanged();

        assertScheduleCount(TENURE);
    }

    private void assertMutationRejected(
            String sql,
            Object... parameters) {

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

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
                                "55000",
                                exception.getSQLState()
                        );

                        assertTrue(
                                exception.getMessage().contains(
                                        "Loan offer repayment schedule records are immutable"
                                )
                        );

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint);
                    }

                    return null;
                }
        );
    }

    private void assertScheduleCount(
            long expectedCount) {

        Long actualCount =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        Long.class,
                        offerId
                );

        assertNotNull(actualCount);

        assertEquals(
                expectedCount,
                actualCount.longValue());
    }

    private void assertOriginalInstallmentUnchanged() {

        assertMoneyEquals(
                originalOpeningBalance,
                readInstallmentMoney("opening_balance"));

        assertMoneyEquals(
                originalInstallmentAmount,
                readInstallmentMoney("installment_amount"));

        assertMoneyEquals(
                originalPrincipalAmount,
                readInstallmentMoney("principal_amount"));

        assertMoneyEquals(
                originalInterestAmount,
                readInstallmentMoney("interest_amount"));

        assertMoneyEquals(
                originalClosingBalance,
                readInstallmentMoney("closing_balance"));
    }

    private BigDecimal readInstallmentMoney(
            String columnName) {

        // Restrict column names to known financial fields.

        String safeColumn = switch (columnName) {

            case "opening_balance",
                 "installment_amount",
                 "principal_amount",
                 "interest_amount",
                 "closing_balance" -> columnName;

            default -> throw new IllegalArgumentException(
                    "Unsupported financial column");
        };

        BigDecimal amount =
                jdbcTemplate.queryForObject(
                        "SELECT " + safeColumn
                                + " FROM loan_offer_repayment_schedule"
                                + " WHERE id = ?",
                        BigDecimal.class,
                        installmentId
                );

        assertNotNull(amount);

        return amount;
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(expected);
        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual);
    }
}
