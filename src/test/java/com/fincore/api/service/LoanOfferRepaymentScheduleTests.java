
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferRepaymentScheduleTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    private UUID staffId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    @BeforeEach
    void setUp() {

        staffId = UUID.randomUUID();

        UUID borrowerId = UUID.randomUUID();

        applicationId = UUID.randomUUID();

        // Create authorized staff account.

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "schedule-staff-"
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
                "schedule-borrower-"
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
                "Repayment schedule integration test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);
    }

    @Test
    void completeRepaymentScheduleIsPersisted() {

        LoanOffer offer = createOffer();

        assertTrue(
                scheduleRepository.existsByOfferId(
                        offer.getId()));

        assertEquals(
                TENURE,
                scheduleRepository.countByOfferId(
                        offer.getId()));

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer);

        assertEquals(TENURE, schedule.size());

        for (int i = 0; i < schedule.size(); i++) {

            LoanOfferRepaymentSchedule installment =
                    schedule.get(i);

            assertNotNull(installment.getId());

            assertNotNull(installment.getCreatedAt());

            assertEquals(
                    offer.getId(),
                    installment.getOfferId());

            assertEquals(
                    i + 1,
                    installment.getInstallmentNumber());
        }
    }

    @Test
    void installmentComponentsEqualInstallmentAmount() {

        LoanOffer offer = createOffer();

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer);

        for (LoanOfferRepaymentSchedule installment
                : schedule) {

            BigDecimal expectedAmount =
                    installment.getPrincipalAmount()
                            .add(
                                    installment
                                            .getInterestAmount());

            assertMoneyEquals(
                    expectedAmount,
                    installment.getInstallmentAmount());
        }
    }

    @Test
    void repaymentBalancesRemainContinuous() {

        LoanOffer offer = createOffer();

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer);

        BigDecimal expectedOpeningBalance = PRINCIPAL;

        for (LoanOfferRepaymentSchedule installment
                : schedule) {

            assertMoneyEquals(
                    expectedOpeningBalance,
                    installment.getOpeningBalance());

            BigDecimal expectedClosingBalance =
                    installment.getOpeningBalance()
                            .subtract(
                                    installment
                                            .getPrincipalAmount());

            assertMoneyEquals(
                    expectedClosingBalance,
                    installment.getClosingBalance());

            expectedOpeningBalance =
                    installment.getClosingBalance();
        }

        assertMoneyEquals(
                BigDecimal.ZERO,
                expectedOpeningBalance);
    }

    @Test
    void totalPrincipalMatchesLoanPrincipal() {

        LoanOffer offer = createOffer();

        BigDecimal totalPrincipal = getSchedule(offer)
                .stream()
                .map(
                        LoanOfferRepaymentSchedule
                                ::getPrincipalAmount)
                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add);

        assertMoneyEquals(
                PRINCIPAL,
                totalPrincipal);
    }

    @Test
    void totalInstallmentsEqualPrincipalPlusInterest() {

        LoanOffer offer = createOffer();

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer);

        BigDecimal totalInterest = schedule.stream()
                .map(
                        LoanOfferRepaymentSchedule
                                ::getInterestAmount)
                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add);

        BigDecimal totalRepayment = schedule.stream()
                .map(
                        LoanOfferRepaymentSchedule
                                ::getInstallmentAmount)
                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add);

        assertMoneyEquals(
                PRINCIPAL.add(totalInterest),
                totalRepayment);
    }

    @Test
    void finalInstallmentClosesLoanBalance() {

        LoanOffer offer = createOffer();

        List<LoanOfferRepaymentSchedule> schedule =
                getSchedule(offer);

        LoanOfferRepaymentSchedule finalInstallment =
                schedule.get(schedule.size() - 1);

        assertEquals(
                TENURE,
                finalInstallment.getInstallmentNumber());

        assertMoneyEquals(
                BigDecimal.ZERO,
                finalInstallment.getClosingBalance());
    }

    @Test
    void differentOfferVersionsHaveSeparateSchedules() {

        LoanOffer firstOffer = createOffer();

        LoanOffer secondOffer = offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                new BigDecimal("14.0000"),
                TENURE
        );

        assertNotEquals(
                firstOffer.getId(),
                secondOffer.getId());

        assertNotEquals(
                firstOffer.getVersion(),
                secondOffer.getVersion());

        List<LoanOfferRepaymentSchedule> firstSchedule =
                getSchedule(firstOffer);

        List<LoanOfferRepaymentSchedule> secondSchedule =
                getSchedule(secondOffer);

        assertEquals(TENURE, firstSchedule.size());
        assertEquals(TENURE, secondSchedule.size());

        for (LoanOfferRepaymentSchedule installment
                : firstSchedule) {

            assertEquals(
                    firstOffer.getId(),
                    installment.getOfferId());
        }

        for (LoanOfferRepaymentSchedule installment
                : secondSchedule) {

            assertEquals(
                    secondOffer.getId(),
                    installment.getOfferId());
        }

        assertNotEquals(
                firstSchedule.get(0).getId(),
                secondSchedule.get(0).getId());

        assertTrue(
                secondSchedule.get(0)
                        .getInterestAmount()
                        .compareTo(
                                firstSchedule.get(0)
                                        .getInterestAmount()) > 0);
    }

    private LoanOffer createOffer() {

        return offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private List<LoanOfferRepaymentSchedule> getSchedule(
            LoanOffer offer) {

        List<LoanOfferRepaymentSchedule> schedule =
                scheduleRepository
                        .findByOfferIdOrderByInstallmentNumberAsc(
                                offer.getId());

        assertEquals(TENURE, schedule.size());

        return schedule;
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual);
    }
}
