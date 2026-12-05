
package com.fincore.api.service;

import com.fincore.api.dto.LoanOfferResponse;
import com.fincore.api.dto.LoanOfferScheduleResponse;
import com.fincore.api.dto.RepaymentInstallment;

import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class LoanOfferQueryService {

    private final LoanApplicationRepository applicationRepository;

    private final LoanOfferRepository offerRepository;

    private final LoanOfferRepaymentScheduleRepository
            repaymentScheduleRepository;

    private final UserAccountRepository userAccountRepository;

    public LoanOfferQueryService(
            LoanApplicationRepository applicationRepository,
            LoanOfferRepository offerRepository,
            LoanOfferRepaymentScheduleRepository
                    repaymentScheduleRepository,
            UserAccountRepository userAccountRepository) {

        this.applicationRepository = applicationRepository;

        this.offerRepository = offerRepository;

        this.repaymentScheduleRepository =
                repaymentScheduleRepository;

        this.userAccountRepository = userAccountRepository;
    }

    // ==========================================
    // STAFF: LIST ALL OFFER VERSIONS
    // ==========================================

    public List<LoanOfferResponse> findAllForStaff(
            UUID staffId,
            UUID applicationId) {

        verifyActiveStaff(staffId);

        verifyApplicationId(applicationId);

        if (!applicationRepository.existsById(applicationId)) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Loan application not found"
            );
        }

        return offerRepository
                .findByApplicationIdOrderByVersionDesc(
                        applicationId
                )
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // ==========================================
    // BORROWER: LIST OWN VISIBLE OFFERS
    // ==========================================

    public List<LoanOfferResponse> findMine(
            UUID borrowerId,
            UUID applicationId) {

        verifyActiveBorrower(borrowerId);

        verifyApplicationId(applicationId);

        applicationRepository
                .findByIdAndBorrowerId(
                        applicationId,
                        borrowerId
                )
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Loan application not found"
                        )
                );

        return offerRepository
                .findByApplicationIdOrderByVersionDesc(
                        applicationId
                )
                .stream()
                .filter(this::isBorrowerVisible)
                .map(this::toResponse)
                .toList();
    }

    // ==========================================
    // BORROWER: RETRIEVE INDIVIDUAL OFFER
    // ==========================================

    public LoanOfferResponse findMineById(
            UUID borrowerId,
            UUID offerId) {

        verifyActiveBorrower(borrowerId);

        LoanOffer offer = findVisibleOwnedOffer(
                borrowerId,
                offerId
        );

        return toResponse(offer);
    }

    // ==========================================
    // BORROWER: RETRIEVE REPAYMENT SCHEDULE
    // ==========================================

    public LoanOfferScheduleResponse findMySchedule(
            UUID borrowerId,
            UUID offerId) {

        verifyActiveBorrower(borrowerId);

        LoanOffer offer = findVisibleOwnedOffer(
                borrowerId,
                offerId
        );

        List<RepaymentInstallment> installments =
                repaymentScheduleRepository
                        .findByOfferIdOrderByInstallmentNumberAsc(
                                offerId
                        )
                        .stream()
                        .map(entry ->
                                new RepaymentInstallment(
                                        entry.getInstallmentNumber(),
                                        entry.getOpeningBalance(),
                                        entry.getInstallmentAmount(),
                                        entry.getPrincipalAmount(),
                                        entry.getInterestAmount(),
                                        entry.getClosingBalance()
                                )
                        )
                        .toList();

        if (installments.size() != offer.getTenureMonths()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer requires a complete repayment schedule"
            );
        }

        return new LoanOfferScheduleResponse(
                offer.getId(),
                offer.getTenureMonths(),
                offer.getPrincipalAmount(),
                offer.getTotalInterest(),
                offer.getTotalRepayment(),
                installments
        );
    }

    // ==========================================
    // OWNERSHIP AND VISIBILITY
    // ==========================================

    private LoanOffer findVisibleOwnedOffer(
            UUID borrowerId,
            UUID offerId) {

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required"
            );
        }

        LoanOffer offer = offerRepository
                .findById(offerId)
                .orElseThrow(this::offerNotFound);

        applicationRepository
                .findByIdAndBorrowerId(
                        offer.getApplicationId(),
                        borrowerId
                )
                .orElseThrow(this::offerNotFound);

        if (!isBorrowerVisible(offer)) {

            throw offerNotFound();
        }

        return offer;
    }

    private boolean isBorrowerVisible(LoanOffer offer) {

        return offer.isIssued()
                || offer.isAccepted();
    }

    private ResponseStatusException offerNotFound() {

        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Loan offer not found"
        );
    }

    private void verifyApplicationId(UUID applicationId) {

        if (applicationId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Application ID is required"
            );
        }
    }

    // ==========================================
    // STAFF AUTHORIZATION
    // ==========================================

    private void verifyActiveStaff(UUID staffId) {

        if (staffId == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Staff account is required"
            );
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
                    "Active operations or admin account required"
            );
        }
    }

    // ==========================================
    // BORROWER AUTHORIZATION
    // ==========================================

    private void verifyActiveBorrower(UUID borrowerId) {

        if (borrowerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Borrower account is required"
            );
        }

        UserAccount borrower = userAccountRepository
                .findById(borrowerId)
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.FORBIDDEN,
                                "Borrower account is not available"
                        )
                );

        if (!"ACTIVE".equals(borrower.getStatus())
                || !"BORROWER".equals(borrower.getRole())) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Active borrower account required"
            );
        }
    }

    // ==========================================
    // ENTITY TO RESPONSE DTO
    // ==========================================

    private LoanOfferResponse toResponse(LoanOffer offer) {

        return new LoanOfferResponse(
                offer.getId(),
                offer.getApplicationId(),
                offer.getVersion(),
                offer.getPrincipalAmount(),
                offer.getAnnualInterestRate(),
                offer.getTenureMonths(),
                offer.getTotalInterest(),
                offer.getTotalRepayment(),
                offer.getStatus(),
                offer.getCreatedAt()
        );
    }
}
