
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.dto.RepaymentInstallment;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LoanOfferService {

    private final LoanApplicationRepository applicationRepository;

    private final LoanOfferRepository offerRepository;

    private final LoanCalculationService calculationService;

    private final UserAccountRepository userAccountRepository;

    private final LoanOfferAuditRepository auditRepository;

    private final LoanOfferRepaymentScheduleRepository
            repaymentScheduleRepository;

    public LoanOfferService(
            LoanApplicationRepository applicationRepository,
            LoanOfferRepository offerRepository,
            LoanCalculationService calculationService,
            UserAccountRepository userAccountRepository,
            LoanOfferAuditRepository auditRepository,
            LoanOfferRepaymentScheduleRepository
                    repaymentScheduleRepository) {

        this.applicationRepository = applicationRepository;

        this.offerRepository = offerRepository;

        this.calculationService = calculationService;

        this.userAccountRepository = userAccountRepository;

        this.auditRepository = auditRepository;

        this.repaymentScheduleRepository =
                repaymentScheduleRepository;
    }

    // ==========================================
    // CREATE DRAFT OFFER
    // ==========================================

    @Transactional
    public LoanOffer createDraft(
            UUID staffId,
            UUID applicationId,
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths) {

        verifyActiveStaff(staffId);

        if (applicationId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Application ID is required");
        }

        LoanCalculationResult calculation =
                calculationService.calculate(
                        principal,
                        annualRate,
                        tenureMonths
                );

        LoanApplication application =
                applicationRepository
                        .findByIdForUpdate(applicationId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan application not found"
                                )
                        );

        if (!"APPROVED".equals(application.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only approved applications can have offers");
        }

        int nextVersion = offerRepository
                .findFirstByApplicationIdOrderByVersionDesc(
                        applicationId)
                .map(offer -> {

                    if (offer.getVersion() == Integer.MAX_VALUE) {

                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Offer version limit reached");
                    }

                    return offer.getVersion() + 1;
                })
                .orElse(1);

        LoanOffer offer = new LoanOffer(
                UUID.randomUUID(),
                applicationId,
                nextVersion,
                calculation.principalAmount(),
                calculation.annualInterestRate(),
                calculation.tenureMonths(),
                calculation.totalInterest(),
                calculation.totalRepayment(),
                "DRAFT"
        );

        LoanOffer savedOffer =
                offerRepository.saveAndFlush(offer);

        persistRepaymentSchedule(
                savedOffer.getId(),
                calculation
        );

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                savedOffer.getId(),
                staffId,
                "DRAFT_CREATED"
        );

        auditRepository.saveAndFlush(audit);

        return savedOffer;
    }

    // ==========================================
    // ISSUE LOAN OFFER
    // ==========================================

    @Transactional
    public LoanOffer issueOffer(
            UUID staffId,
            UUID offerId) {

        // 1. Verify staff authorization.

        verifyActiveStaff(staffId);

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required");
        }

        // 2. Identify the associated application.

        LoanOffer existingOffer =
                offerRepository.findById(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        UUID applicationId =
                existingOffer.getApplicationId();

        // 3. Acquire application-level lock first.
        //
        // Consistent locking order:
        // Application -> Offer.

        LoanApplication application =
                applicationRepository
                        .findByIdForUpdate(applicationId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan application not found"
                                )
                        );

        // 4. Acquire the offer-level lock.
        //
        // Read the current status through a scalar query
        // to avoid using potentially stale managed state.

        LoanOffer offer =
                offerRepository
                        .findByIdForUpdate(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        // Refresh the locked entity before validating it.

        entityManager.refresh(offer);

        if (!applicationId.equals(
                offer.getApplicationId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer application has changed");
        }

        // 5. Verify application eligibility.

        if (!"APPROVED".equals(application.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only approved applications can have issued offers");
        }

        // 6. Verify the current offer status.

        if (!offer.isDraft()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only draft loan offers can be issued");
        }

        // 7. Prevent conflicting issued or accepted offers
        // for the same loan application.

        List<LoanOffer> applicationOffers =
                offerRepository
                        .findByApplicationIdOrderByVersionDesc(
                                applicationId
                        );

        boolean conflictingOfferExists =
                applicationOffers.stream()
                        .filter(otherOffer ->
                                !offerId.equals(
                                        otherOffer.getId()))
                        .anyMatch(otherOffer ->
                                otherOffer.isIssued()
                                        || otherOffer.isAccepted());

        if (conflictingOfferExists) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Application already has an issued or accepted offer");
        }

        // 8. Verify mandatory schedule completeness.

        long installmentCount =
                repaymentScheduleRepository
                        .countByOfferId(offerId);

        if (installmentCount != offer.getTenureMonths()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer requires a complete repayment schedule");
        }

        // 9. Perform the controlled lifecycle transition.

        offer.issue();

        // V9 and V17 independently validate the update.

        LoanOffer issuedOffer =
                offerRepository.saveAndFlush(offer);

        // 10. Record the immutable issuance audit.

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                issuedOffer.getId(),
                staffId,
                "ISSUED"
        );

        auditRepository.saveAndFlush(audit);

        // 11. Both status and audit commit together.

        return issuedOffer;
    }

    // ==========================================
    // PERSISTENCE CONTEXT
    // ==========================================

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    // ==========================================
    // REPAYMENT SCHEDULE PERSISTENCE
    // ==========================================

    private void persistRepaymentSchedule(
            UUID offerId,
            LoanCalculationResult calculation) {

        List<RepaymentInstallment> calculatedSchedule =
                calculation.repaymentSchedule();

        if (calculatedSchedule.size()
                != calculation.tenureMonths()) {

            throw new IllegalStateException(
                    "Repayment schedule does not match loan tenure");
        }

        List<LoanOfferRepaymentSchedule> schedule =
                new ArrayList<>(calculatedSchedule.size());

        for (RepaymentInstallment installment
                : calculatedSchedule) {

            LoanOfferRepaymentSchedule scheduleEntry =
                    new LoanOfferRepaymentSchedule(
                            UUID.randomUUID(),
                            offerId,
                            installment.installmentNumber(),
                            installment.openingBalance(),
                            installment.installmentAmount(),
                            installment.principalAmount(),
                            installment.interestAmount(),
                            installment.closingBalance()
                    );

            schedule.add(scheduleEntry);
        }

        repaymentScheduleRepository
                .saveAllAndFlush(schedule);
    }

    // ==========================================
    // STAFF AUTHORIZATION
    // ==========================================

    private void verifyActiveStaff(UUID staffId) {

        if (staffId == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Staff account is required");
        }

        UserAccount staff = userAccountRepository
                .findById(staffId)
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.FORBIDDEN,
                                "Staff account not available"
                        )
                );

        boolean allowedRole =
                "ADMIN".equals(staff.getRole())
                        || "OPERATIONS".equals(staff.getRole());

        if (!"ACTIVE".equals(staff.getStatus())
                || !allowedRole) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Active operations or admin account required");
        }
    }
}
