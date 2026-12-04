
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
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferScheduleBackfillTests {

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID applicationId;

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

        UUID borrowerId = UUID.randomUUID();

        applicationId = UUID.randomUUID();

        // Create borrower account.

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "backfill-borrower-"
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
                "Historical schedule backfill test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);
    }

    @Test
    void missingScheduleIsSuccessfullyBackfilled() {

        LoanOffer offer = createHistoricalOffer(
                TOTAL_INTEREST,
                TOTAL_REPAYMENT
        );

        assertEquals(
                0L,
                scheduleRepository.countByOfferId(
                        offer.getId()));

        int inserted =
                backfillService.backfillOffer(
                        offer.getId());

        assertEquals(TENURE, inserted);

        assertEquals(
                (long) TENURE,
                scheduleRepository.countByOfferId(
                        offer.getId()));
    }

    @Test
    void backfilledScheduleMatchesContractualTotals() {

        LoanOffer offer = createHistoricalOffer(
                TOTAL_INTEREST,
                TOTAL_REPAYMENT
        );

        backfillService.backfillOffer(
                offer.getId());

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer.getId());

        BigDecimal totalPrincipal = BigDecimal.ZERO;
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalRepayment = BigDecimal.ZERO;

        BigDecimal expectedOpeningBalance = PRINCIPAL;

        assertEquals(TENURE, schedule.size());

        for (int i = 0; i < schedule.size(); i++) {

            LoanOfferRepaymentSchedule installment =
                    schedule.get(i);

            assertEquals(
                    i + 1,
                    installment.getInstallmentNumber());

            assertMoneyEquals(
                    expectedOpeningBalance,
                    installment.getOpeningBalance());

            assertMoneyEquals(
                    installment.getPrincipalAmount()
                            .add(
                                    installment
                                            .getInterestAmount()),
                    installment.getInstallmentAmount());

            assertMoneyEquals(
                    installment.getOpeningBalance()
                            .subtract(
                                    installment
                                            .getPrincipalAmount()),
                    installment.getClosingBalance());

            totalPrincipal = totalPrincipal.add(
                    installment.getPrincipalAmount());

            totalInterest = totalInterest.add(
                    installment.getInterestAmount());

            totalRepayment = totalRepayment.add(
                    installment.getInstallmentAmount());

            expectedOpeningBalance =
                    installment.getClosingBalance();
        }

        assertMoneyEquals(
                PRINCIPAL,
                totalPrincipal);

        assertMoneyEquals(
                TOTAL_INTEREST,
                totalInterest);

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                totalRepayment);

        assertMoneyEquals(
                BigDecimal.ZERO,
                expectedOpeningBalance);
    }

    @Test
    void repeatedBackfillDoesNotCreateDuplicates() {

        LoanOffer offer = createHistoricalOffer(
                TOTAL_INTEREST,
                TOTAL_REPAYMENT
        );

        int firstExecution =
                backfillService.backfillOffer(
                        offer.getId());

        List<UUID> originalIds =
                getSchedule(offer.getId())
                        .stream()
                        .map(
                                LoanOfferRepaymentSchedule
                                        ::getId)
                        .toList();

        int secondExecution =
                backfillService.backfillOffer(
                        offer.getId());

        List<UUID> currentIds =
                getSchedule(offer.getId())
                        .stream()
                        .map(
                                LoanOfferRepaymentSchedule
                                        ::getId)
                        .toList();

        assertEquals(TENURE, firstExecution);

        assertEquals(0, secondExecution);

        assertEquals(originalIds, currentIds);

        assertEquals(
                (long) TENURE,
                scheduleRepository.countByOfferId(
                        offer.getId()));
    }

    @Test
    void financialMismatchPreventsBackfill() {

        // Internally consistent contractual totals,
        // but different from the calculation engine.

        LoanOffer offer = createHistoricalOffer(
                new BigDecimal("7000.00"),
                new BigDecimal("107000.00")
        );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> backfillService.backfillOffer(
                                offer.getId())
                );

        assertTrue(
                exception.getMessage().contains(
                        "Financial reconciliation failed"));

        assertEquals(
                0L,
                countPersistedInstallments(
                        offer.getId()));
    }

    @Test
    void incompleteExistingScheduleIsRejected() {

        LoanOffer offer = createHistoricalOffer(
                TOTAL_INTEREST,
                TOTAL_REPAYMENT
        );

        // Deliberately create a partial schedule.

        LoanOfferRepaymentSchedule installment =
                new LoanOfferRepaymentSchedule(
                        UUID.randomUUID(),
                        offer.getId(),
                        1,
                        new BigDecimal("100000.00"),
                        new BigDecimal("8884.88"),
                        new BigDecimal("7884.88"),
                        new BigDecimal("1000.00"),
                        new BigDecimal("92115.12")
                );

        scheduleRepository.saveAndFlush(installment);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> backfillService.backfillOffer(
                                offer.getId())
                );

        assertTrue(
                exception.getMessage().contains(
                        "Existing repayment schedule is incomplete"));

        // The service must not silently append
        // installments to an inconsistent schedule.

        assertEquals(
                1L,
                countPersistedInstallments(
                        offer.getId()));
    }

    @Test
    void nonexistentOfferIsRejected() {

        UUID nonexistentOfferId = UUID.randomUUID();

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> backfillService.backfillOffer(
                                nonexistentOfferId)
                );

        assertTrue(
                exception.getMessage().contains(
                        "Loan offer not found"));

        assertEquals(
                0L,
                countPersistedInstallments(
                        nonexistentOfferId));
    }

    @Test
    void nullOfferIdIsRejected() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> backfillService.backfillOffer(null)
                );

        assertTrue(
                exception.getMessage().contains(
                        "Offer ID is required"));
    }

    private LoanOffer createHistoricalOffer(
            BigDecimal totalInterest,
            BigDecimal totalRepayment) {

        // Persist directly through the repository
        // to simulate an offer created before V12.
        //
        // The normal LoanOfferService automatically
        // creates repayment schedules.

        LoanOffer offer = new LoanOffer(
                UUID.randomUUID(),
                applicationId,
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                totalInterest,
                totalRepayment,
                "DRAFT"
        );

        return offerRepository.saveAndFlush(offer);
    }

    private List<LoanOfferRepaymentSchedule> getSchedule(
            UUID offerId) {

        return scheduleRepository
                .findByOfferIdOrderByInstallmentNumberAsc(
                        offerId);
    }

    private long countPersistedInstallments(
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

        return count;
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
