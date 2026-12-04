
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.dto.RepaymentInstallment;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LoanOfferScheduleBackfillService {

    private final JdbcTemplate jdbcTemplate;

    private final LoanCalculationService calculationService;

    private final LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    public LoanOfferScheduleBackfillService(
            JdbcTemplate jdbcTemplate,
            LoanCalculationService calculationService,
            LoanOfferRepaymentScheduleRepository
                    scheduleRepository) {

        this.jdbcTemplate = jdbcTemplate;
        this.calculationService = calculationService;
        this.scheduleRepository = scheduleRepository;
    }

    @Transactional
    public int backfillOffer(UUID offerId) {

        if (offerId == null) {

            throw new IllegalArgumentException(
                    "Offer ID is required");
        }

        // 1. Lock the historical offer and retrieve
        // its original contractual financial terms.

        HistoricalOffer offer = loadAndLockOffer(offerId);

        // 2. Inspect existing repayment installments.

        List<LoanOfferRepaymentSchedule> existingSchedule =
                scheduleRepository
                        .findByOfferIdOrderByInstallmentNumberAsc(
                                offerId);

        // 3. Recalculate using the existing engine.

        LoanCalculationResult calculation =
                calculationService.calculate(
                        offer.principal(),
                        offer.annualRate(),
                        offer.tenureMonths()
                );

        // 4. Reconcile calculated financial values
        // against the original contractual terms.

        validateFinancialTerms(offer, calculation);

        List<RepaymentInstallment> calculatedSchedule =
                calculation.repaymentSchedule();

        validateCalculatedSchedule(
                offer,
                calculatedSchedule);

        // 5. Prevent duplicate or partial backfill.

        if (!existingSchedule.isEmpty()) {

            validateExistingSchedule(
                    existingSchedule,
                    calculatedSchedule);

            // Existing schedule is complete and matches
            // the calculation. No additional writes needed.

            return 0;
        }

        // 6. Prepare missing repayment installments.

        List<LoanOfferRepaymentSchedule> newSchedule =
                new ArrayList<>(calculatedSchedule.size());

        for (RepaymentInstallment installment
                : calculatedSchedule) {

            newSchedule.add(
                    new LoanOfferRepaymentSchedule(
                            UUID.randomUUID(),
                            offerId,
                            installment.installmentNumber(),
                            installment.openingBalance(),
                            installment.installmentAmount(),
                            installment.principalAmount(),
                            installment.interestAmount(),
                            installment.closingBalance()
                    )
            );
        }

        // 7. Persist the entire schedule atomically.

        scheduleRepository.saveAllAndFlush(newSchedule);

        // 8. Verify the persisted installment count.

        long persistedCount =
                scheduleRepository.countByOfferId(offerId);

        if (persistedCount != offer.tenureMonths()) {

            throw new IllegalStateException(
                    "Persisted schedule count does not match tenure");
        }

        return newSchedule.size();
    }

    private HistoricalOffer loadAndLockOffer(UUID offerId) {

        List<HistoricalOffer> offers = jdbcTemplate.query(
                """
                SELECT
                    principal_amount,
                    annual_interest_rate,
                    tenure_months,
                    total_interest,
                    total_repayment
                FROM loan_offers
                WHERE id = ?
                FOR UPDATE
                """,
                (rs, rowNum) -> new HistoricalOffer(
                        rs.getBigDecimal("principal_amount"),
                        rs.getBigDecimal("annual_interest_rate"),
                        rs.getInt("tenure_months"),
                        rs.getBigDecimal("total_interest"),
                        rs.getBigDecimal("total_repayment")
                ),
                offerId
        );

        if (offers.isEmpty()) {

            throw new IllegalArgumentException(
                    "Loan offer not found");
        }

        return offers.get(0);
    }

    private void validateFinancialTerms(
            HistoricalOffer offer,
            LoanCalculationResult calculation) {

        requireMoneyMatch(
                offer.principal(),
                calculation.principalAmount(),
                "Principal");

        requireMoneyMatch(
                offer.annualRate(),
                calculation.annualInterestRate(),
                "Annual interest rate");

        if (offer.tenureMonths()
                != calculation.tenureMonths()) {

            throw new IllegalStateException(
                    "Historical loan tenure mismatch");
        }

        requireMoneyMatch(
                offer.totalInterest(),
                calculation.totalInterest(),
                "Total interest");

        requireMoneyMatch(
                offer.totalRepayment(),
                calculation.totalRepayment(),
                "Total repayment");

        requireMoneyMatch(
                offer.principal().add(offer.totalInterest()),
                offer.totalRepayment(),
                "Contractual financial identity");
    }

    private void validateCalculatedSchedule(
            HistoricalOffer offer,
            List<RepaymentInstallment> schedule) {

        if (schedule == null
                || schedule.size() != offer.tenureMonths()) {

            throw new IllegalStateException(
                    "Calculated schedule does not match tenure");
        }

        BigDecimal totalPrincipal = BigDecimal.ZERO;
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalRepayment = BigDecimal.ZERO;

        BigDecimal expectedOpeningBalance =
                offer.principal();

        for (int i = 0; i < schedule.size(); i++) {

            RepaymentInstallment installment =
                    schedule.get(i);

            if (installment.installmentNumber() != i + 1) {

                throw new IllegalStateException(
                        "Invalid installment sequence");
            }

            requireMoneyMatch(
                    expectedOpeningBalance,
                    installment.openingBalance(),
                    "Opening balance");

            requireMoneyMatch(
                    installment.principalAmount()
                            .add(installment.interestAmount()),
                    installment.installmentAmount(),
                    "Installment components");

            requireMoneyMatch(
                    installment.openingBalance()
                            .subtract(
                                    installment.principalAmount()),
                    installment.closingBalance(),
                    "Closing balance");

            totalPrincipal = totalPrincipal.add(
                    installment.principalAmount());

            totalInterest = totalInterest.add(
                    installment.interestAmount());

            totalRepayment = totalRepayment.add(
                    installment.installmentAmount());

            expectedOpeningBalance =
                    installment.closingBalance();
        }

        requireMoneyMatch(
                offer.principal(),
                totalPrincipal,
                "Schedule total principal");

        requireMoneyMatch(
                offer.totalInterest(),
                totalInterest,
                "Schedule total interest");

        requireMoneyMatch(
                offer.totalRepayment(),
                totalRepayment,
                "Schedule total repayment");

        requireMoneyMatch(
                BigDecimal.ZERO,
                expectedOpeningBalance,
                "Final closing balance");
    }

    private void validateExistingSchedule(
            List<LoanOfferRepaymentSchedule> existing,
            List<RepaymentInstallment> calculated) {

        if (existing.size() != calculated.size()) {

            throw new IllegalStateException(
                    "Existing repayment schedule is incomplete or excessive");
        }

        for (int i = 0; i < existing.size(); i++) {

            LoanOfferRepaymentSchedule stored =
                    existing.get(i);

            RepaymentInstallment expected =
                    calculated.get(i);

            if (stored.getInstallmentNumber()
                    != expected.installmentNumber()) {

                throw new IllegalStateException(
                        "Existing installment sequence mismatch");
            }

            requireMoneyMatch(
                    expected.openingBalance(),
                    stored.getOpeningBalance(),
                    "Existing opening balance");

            requireMoneyMatch(
                    expected.installmentAmount(),
                    stored.getInstallmentAmount(),
                    "Existing installment amount");

            requireMoneyMatch(
                    expected.principalAmount(),
                    stored.getPrincipalAmount(),
                    "Existing principal amount");

            requireMoneyMatch(
                    expected.interestAmount(),
                    stored.getInterestAmount(),
                    "Existing interest amount");

            requireMoneyMatch(
                    expected.closingBalance(),
                    stored.getClosingBalance(),
                    "Existing closing balance");
        }
    }

    private void requireMoneyMatch(
            BigDecimal expected,
            BigDecimal actual,
            String fieldName) {

        if (expected == null
                || actual == null
                || expected.compareTo(actual) != 0) {

            throw new IllegalStateException(
                    "Financial reconciliation failed: "
                            + fieldName
                            + ". Expected "
                            + expected
                            + ", found "
                            + actual);
        }
    }

    private record HistoricalOffer(
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths,
            BigDecimal totalInterest,
            BigDecimal totalRepayment) {
    }
}
