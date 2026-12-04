
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferFinancialReconciliationTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID staffId;
    private UUID borrowerId;

    @BeforeEach
    void setUp() {

        staffId = UUID.randomUUID();
        borrowerId = UUID.randomUUID();

        // Create authorized staff account.

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "reconciliation-staff-"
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
                "reconciliation-borrower-"
                        + borrowerId
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);
    }

    @ParameterizedTest
    @CsvSource({
            "100000.00, 12.0000, 12",
            "50000.00, 0.0000, 12",
            "75000.00, 15.5000, 24",
            "25000.00, 10.0000, 1",
            "500000.00, 9.7500, 120"
    })
    void persistedScheduleMatchesOfferFinancialTotals(
            String principalValue,
            String annualRateValue,
            int tenureMonths) {

        BigDecimal principal =
                new BigDecimal(principalValue);

        BigDecimal annualRate =
                new BigDecimal(annualRateValue);

        UUID applicationId = UUID.randomUUID();

        // Create approved loan application.

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(principal);

        application.setRequestedTenureMonths(
                tenureMonths);

        application.setPurpose(
                "Financial reconciliation test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Create offer and persist repayment schedule.

        LoanOffer offer = offerService.createDraft(
                staffId,
                applicationId,
                principal,
                annualRate,
                tenureMonths
        );

        UUID offerId = offer.getId();

        // Read contractual values directly from PostgreSQL.

        BigDecimal storedPrincipal = readMoney(
                """
                SELECT principal_amount
                FROM loan_offers
                WHERE id = ?
                """,
                offerId
        );

        BigDecimal storedInterest = readMoney(
                """
                SELECT total_interest
                FROM loan_offers
                WHERE id = ?
                """,
                offerId
        );

        BigDecimal storedRepayment = readMoney(
                """
                SELECT total_repayment
                FROM loan_offers
                WHERE id = ?
                """,
                offerId
        );

        Integer storedTenure =
                jdbcTemplate.queryForObject(
                        """
                        SELECT tenure_months
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        Integer.class,
                        offerId
                );

        // Calculate actual totals using persisted installments.

        BigDecimal schedulePrincipal = readMoney(
                """
                SELECT SUM(principal_amount)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                offerId
        );

        BigDecimal scheduleInterest = readMoney(
                """
                SELECT SUM(interest_amount)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                offerId
        );

        BigDecimal scheduleRepayment = readMoney(
                """
                SELECT SUM(installment_amount)
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                """,
                offerId
        );

        Long scheduleCount =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        Long.class,
                        offerId
                );

        // Verify original requested principal.

        assertMoneyEquals(
                principal,
                storedPrincipal);

        // Verify total principal reconciliation.

        assertMoneyEquals(
                storedPrincipal,
                schedulePrincipal);

        // Verify total interest reconciliation.

        assertMoneyEquals(
                storedInterest,
                scheduleInterest);

        // Verify total repayment reconciliation.

        assertMoneyEquals(
                storedRepayment,
                scheduleRepayment);

        // Verify offer-level financial identity.

        assertMoneyEquals(
                storedPrincipal.add(storedInterest),
                storedRepayment);

        // Verify tenure and installment count.

        assertEquals(
                tenureMonths,
                storedTenure);

        assertEquals(
                (long) tenureMonths,
                scheduleCount);

        // Verify initial opening balance.

        BigDecimal firstOpeningBalance = readMoney(
                """
                SELECT opening_balance
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                  AND installment_number = 1
                """,
                offerId
        );

        assertMoneyEquals(
                storedPrincipal,
                firstOpeningBalance);

        // Verify final closing balance.

        BigDecimal finalClosingBalance =
                jdbcTemplate.queryForObject(
                        """
                        SELECT closing_balance
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                          AND installment_number = ?
                        """,
                        BigDecimal.class,
                        offerId,
                        tenureMonths
                );

        assertMoneyEquals(
                BigDecimal.ZERO,
                finalClosingBalance);

        // Zero-interest offers must not charge interest.

        if (annualRate.signum() == 0) {

            assertMoneyEquals(
                    BigDecimal.ZERO,
                    storedInterest);

            assertMoneyEquals(
                    principal,
                    storedRepayment);
        }
    }

    private BigDecimal readMoney(
            String sql,
            UUID offerId) {

        BigDecimal result =
                jdbcTemplate.queryForObject(
                        sql,
                        BigDecimal.class,
                        offerId
                );

        assertNotNull(result);

        return result;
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
