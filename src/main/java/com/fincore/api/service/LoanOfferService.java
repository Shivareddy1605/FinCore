
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class LoanOfferService {

    private final LoanApplicationRepository applicationRepository;
    private final LoanOfferRepository offerRepository;
    private final LoanCalculationService calculationService;
    private final UserAccountRepository userAccountRepository;
    private final LoanOfferAuditRepository auditRepository;

    public LoanOfferService(
            LoanApplicationRepository applicationRepository,
            LoanOfferRepository offerRepository,
            LoanCalculationService calculationService,
            UserAccountRepository userAccountRepository,
            LoanOfferAuditRepository auditRepository) {

        this.applicationRepository = applicationRepository;
        this.offerRepository = offerRepository;
        this.calculationService = calculationService;
        this.userAccountRepository = userAccountRepository;
        this.auditRepository = auditRepository;
    }

    @Transactional
    public LoanOffer createDraft(
            UUID staffId,
            UUID applicationId,
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths) {

        // 1. Verify staff authorization.
        verifyActiveStaff(staffId);

        if (applicationId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Application ID is required");
        }

        // 2. Calculate financial terms internally.
        LoanCalculationResult calculation =
                calculationService.calculate(
                        principal,
                        annualRate,
                        tenureMonths
                );

        // 3. Lock the application.
        LoanApplication application = applicationRepository
                .findByIdForUpdate(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Loan application not found"));

        if (!"APPROVED".equals(application.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only approved applications can have offers");
        }

        // 4. Allocate the next offer version.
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

        // 5. Create the draft offer.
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

        // 6. Record the creation audit.
        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                savedOffer.getId(),
                staffId,
                "DRAFT_CREATED"
        );

        auditRepository.saveAndFlush(audit);

        // 7. Return the saved offer.
        return savedOffer;
    }

    private void verifyActiveStaff(UUID staffId) {

        if (staffId == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Staff account is required");
        }

        UserAccount staff = userAccountRepository
                .findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Staff account not available"));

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
