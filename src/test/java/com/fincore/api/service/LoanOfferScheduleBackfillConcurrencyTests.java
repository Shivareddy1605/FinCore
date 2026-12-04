
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferScheduleBackfillConcurrencyTests {

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    @Test
    void concurrentBackfillDoesNotCreateDuplicateInstallments()
            throws Exception {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            // Create borrower.

            UserAccount borrower =
                    new UserAccount(borrowerId);

            borrower.setEmail(
                    "backfill-concurrent-"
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
                    "Concurrent backfill verification");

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

            assertEquals(
                    0L,
                    scheduleRepository.countByOfferId(offerId));

            // Prepare simultaneous requests.

            Callable<Integer> task = () -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Concurrent backfill start timed out");
                }

                return backfillService.backfillOffer(offerId);
            };

            Future<Integer> first = executor.submit(task);
            Future<Integer> second = executor.submit(task);

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Both workers must be ready");

            start.countDown();

            int firstInserted =
                    first.get(30, TimeUnit.SECONDS);

            int secondInserted =
                    second.get(30, TimeUnit.SECONDS);

            // Exactly one request must create the schedule.

            assertTrue(
                    (firstInserted == TENURE
                            && secondInserted == 0)
                    ||
                    (firstInserted == 0
                            && secondInserted == TENURE)
            );

            assertEquals(
                    TENURE,
                    firstInserted + secondInserted);

            // Verify persisted installments.

            assertEquals(
                    (long) TENURE,
                    scheduleRepository.countByOfferId(offerId));

            List<LoanOfferRepaymentSchedule> schedule =
                    scheduleRepository
                            .findByOfferIdOrderByInstallmentNumberAsc(
                                    offerId);

            assertEquals(TENURE, schedule.size());

            long uniqueIds = schedule.stream()
                    .map(LoanOfferRepaymentSchedule::getId)
                    .distinct()
                    .count();

            assertEquals((long) TENURE, uniqueIds);

            // Verify financial integrity.

            BigDecimal totalPrincipal = BigDecimal.ZERO;
            BigDecimal totalInterest = BigDecimal.ZERO;
            BigDecimal totalRepayment = BigDecimal.ZERO;

            BigDecimal expectedOpeningBalance = PRINCIPAL;

            for (int i = 0; i < schedule.size(); i++) {

                LoanOfferRepaymentSchedule installment =
                        schedule.get(i);

                assertEquals(
                        i + 1,
                        installment.getInstallmentNumber());

                assertEquals(
                        offerId,
                        installment.getOfferId());

                assertNotNull(installment.getCreatedAt());

                assertMoneyEquals(
                        expectedOpeningBalance,
                        installment.getOpeningBalance());

                assertMoneyEquals(
                        installment.getPrincipalAmount()
                                .add(installment.getInterestAmount()),
                        installment.getInstallmentAmount());

                assertMoneyEquals(
                        installment.getOpeningBalance()
                                .subtract(installment.getPrincipalAmount()),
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

            assertMoneyEquals(PRINCIPAL, totalPrincipal);

            assertMoneyEquals(TOTAL_INTEREST, totalInterest);

            assertMoneyEquals(TOTAL_REPAYMENT, totalRepayment);

            assertMoneyEquals(
                    BigDecimal.ZERO,
                    expectedOpeningBalance);

            // Verify repeated execution remains safe.

            assertEquals(
                    0,
                    backfillService.backfillOffer(offerId));

            assertEquals(
                    (long) TENURE,
                    scheduleRepository.countByOfferId(offerId));

            System.out.println();
            System.out.println(
                    "=== CONCURRENT BACKFILL VERIFICATION ===");

            System.out.println(
                    "First request inserted: " + firstInserted);

            System.out.println(
                    "Second request inserted: " + secondInserted);

            System.out.println(
                    "Total persisted installments: " + schedule.size());

            System.out.println(
                    "Unique installment IDs: " + uniqueIds);

            System.out.println(
                    "Total principal: " + totalPrincipal);

            System.out.println(
                    "Total interest: " + totalInterest);

            System.out.println(
                    "Total repayment: " + totalRepayment);

            System.out.println(
                    "Final closing balance: " + expectedOpeningBalance);

            System.out.println(
                    "========================================");

        } finally {

            start.countDown();
            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Backfill workers did not terminate safely");
            }

            /*
             * Preserve committed test records because
             * V13 prevents repayment schedule deletion.
             *
             * TODO: Disposable test database isolation.
             */
        }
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
}
