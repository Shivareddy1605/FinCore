
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.anyList;

@SpringBootTest
class LoanOfferScheduleBackfillRollbackTests {

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    private UUID borrowerId;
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

        borrowerId = UUID.randomUUID();
        applicationId = UUID.randomUUID();
        offerId = UUID.randomUUID();

        // Create committed borrower account.

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "backfill-rollback-"
                        + borrowerId
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        // Create committed approved application.

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(PRINCIPAL);
        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Backfill transaction rollback test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Create historical offer without a schedule.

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
    }

    @Test
    void failureAfterInsertionRollsBackEntireSchedule() {

        // Verify the original historical offer exists.

        assertTrue(
                offerRepository.existsById(offerId));

        assertEquals(
                0L,
                countPersistedInstallments());

        // Simulate failure after actual installment insertion.

        doAnswer(invocation -> {

            // Confirm that all installments have been
            // written inside the active transaction.

            assertEquals(
                    (long) TENURE,
                    countPersistedInstallments());

            throw new DataIntegrityViolationException(
                    "Simulated post-insertion verification failure");

        }).when(scheduleRepository)
                .countByOfferId(offerId);

        // Expect a Spring data access exception.

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> backfillService.backfillOffer(
                                offerId)
                );

        assertTrue(
                exception.getMessage().contains(
                        "Simulated post-insertion verification failure"));

        // Verify that persistence was attempted.

        verify(scheduleRepository, times(1))
                .saveAllAndFlush(anyList());

        verify(scheduleRepository, times(1))
                .countByOfferId(offerId);

        // Verify committed database state after rollback.

        assertEquals(
                0L,
                countPersistedInstallments());

        List<LoanOfferRepaymentSchedule> schedule =
                scheduleRepository
                        .findByOfferIdOrderByInstallmentNumberAsc(
                                offerId);

        assertTrue(schedule.isEmpty());

        // Original historical offer must survive.

        assertTrue(
                offerRepository.existsById(offerId));

        // Verify original financial terms.

        assertMoneyEquals(
                PRINCIPAL,
                readOfferMoney(
                        """
                        SELECT principal_amount
                        FROM loan_offers
                        WHERE id = ?
                        """
                ));

        assertMoneyEquals(
                ANNUAL_RATE,
                readOfferMoney(
                        """
                        SELECT annual_interest_rate
                        FROM loan_offers
                        WHERE id = ?
                        """
                ));

        assertMoneyEquals(
                TOTAL_INTEREST,
                readOfferMoney(
                        """
                        SELECT total_interest
                        FROM loan_offers
                        WHERE id = ?
                        """
                ));

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                readOfferMoney(
                        """
                        SELECT total_repayment
                        FROM loan_offers
                        WHERE id = ?
                        """
                ));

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

        assertEquals(TENURE, storedTenure);

        String status = jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_offers
                WHERE id = ?
                """,
                String.class,
                offerId
        );

        assertEquals("DRAFT", status);

        // Original application must remain approved.

        LoanApplication application =
                applicationRepository
                        .findById(applicationId)
                        .orElseThrow();

        assertEquals(
                "APPROVED",
                application.getStatus());

        System.out.println();
        System.out.println(
                "=== BACKFILL ROLLBACK VERIFICATION ===");

        System.out.println(
                "Installments written before failure: "
                        + TENURE);

        System.out.println(
                "Committed installments after rollback: "
                        + countPersistedInstallments());

        System.out.println(
                "Original offer preserved: "
                        + offerRepository.existsById(offerId));

        System.out.println(
                "Original financial terms: VERIFIED");

        System.out.println(
                "======================================");
    }

    private long countPersistedInstallments() {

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

    private BigDecimal readOfferMoney(String sql) {

        BigDecimal amount =
                jdbcTemplate.queryForObject(
                        sql,
                        BigDecimal.class,
                        offerId
                );

        assertNotNull(amount);

        return amount;
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual);
    }

    @AfterEach
    void cleanUp() {

        // Remove setup records only when no committed
        // repayment installments remain.

        if (offerId != null
                && countPersistedInstallments() == 0L) {

            offerRepository.deleteById(offerId);

            applicationRepository.deleteById(
                    applicationId);

            userRepository.deleteById(borrowerId);
        }
    }
}
