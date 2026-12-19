
package com.fincore.api.service;

import com.fincore.api.config.SystemActorIdentity;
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

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

    private final LoanOfferValidityPolicy validityPolicy;

    @PersistenceContext
    private EntityManager entityManager;

    public LoanOfferService(
            LoanApplicationRepository applicationRepository,
            LoanOfferRepository offerRepository,
            LoanCalculationService calculationService,
            UserAccountRepository userAccountRepository,
            LoanOfferAuditRepository auditRepository,
            LoanOfferRepaymentScheduleRepository repaymentScheduleRepository,
            LoanOfferValidityPolicy validityPolicy) {

        this.applicationRepository = applicationRepository;

        this.offerRepository = offerRepository;

        this.calculationService = calculationService;

        this.userAccountRepository = userAccountRepository;

        this.auditRepository = auditRepository;

        this.repaymentScheduleRepository =
                repaymentScheduleRepository;

        this.validityPolicy = validityPolicy;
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

        verifyActiveStaff(staffId);

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required");
        }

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

        // Maintain consistent lock ordering:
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

        LoanOffer offer =
                offerRepository
                        .findByIdForUpdate(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        entityManager.refresh(offer);

        if (!applicationId.equals(
                offer.getApplicationId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer application has changed");
        }

        if (!"APPROVED".equals(application.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only approved applications can have issued offers");
        }

        if (!offer.isDraft()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only draft loan offers can be issued");
        }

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

        long installmentCount =
                repaymentScheduleRepository
                        .countByOfferId(offerId);

        if (installmentCount != offer.getTenureMonths()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer requires a complete repayment schedule");
        }

        // ==========================================
        // ASSIGN CONTRACTUAL VALIDITY TIMESTAMPS
        // ==========================================

        OffsetDateTime issuedAt =
                currentDatabaseTime();

        OffsetDateTime expiresAt =
                validityPolicy.calculateExpiration(
                        issuedAt
                );

        offer.issue(
                issuedAt,
                expiresAt
        );

        LoanOffer issuedOffer =
                offerRepository.saveAndFlush(offer);

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                issuedOffer.getId(),
                staffId,
                "ISSUED"
        );

        auditRepository.saveAndFlush(audit);

        return issuedOffer;
    }

    // ==========================================
    // ACCEPT LOAN OFFER
    // ==========================================

    @Transactional
    public LoanOffer acceptOffer(
            UUID borrowerId,
            UUID offerId) {

        verifyActiveBorrower(borrowerId);

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required");
        }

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

        // Verify ownership before acquiring locks.

        applicationRepository
                .findByIdAndBorrowerId(
                        applicationId,
                        borrowerId
                )
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Loan offer not found"
                        )
                );

        // Maintain consistent lock ordering:
        // Application -> Offer.

        LoanApplication application =
                applicationRepository
                        .findByIdForUpdate(applicationId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        entityManager.refresh(application);

        if (!borrowerId.equals(
                application.getBorrowerId())) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Loan offer not found");
        }

        LoanOffer offer =
                offerRepository
                        .findByIdForUpdate(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        entityManager.refresh(offer);

        if (!applicationId.equals(
                offer.getApplicationId())) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Loan offer not found");
        }

        if (!"APPROVED".equals(application.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only offers for approved applications can be accepted");
        }

        if (!offer.isIssued()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only issued loan offers can be accepted");
        }

        long installmentCount =
                repaymentScheduleRepository
                        .countByOfferId(offerId);

        if (installmentCount != offer.getTenureMonths()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer requires a complete repayment schedule");
        }

        // ==========================================
        // ENFORCE ACCEPTANCE DEADLINE
        // ==========================================

        verifyAcceptanceDeadline(offer);

        offer.accept();

        LoanOffer acceptedOffer =
                offerRepository.saveAndFlush(offer);

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                acceptedOffer.getId(),
                borrowerId,
                "ACCEPTED"
        );

        auditRepository.saveAndFlush(audit);

        return acceptedOffer;
    }

    // ==========================================
    // WITHDRAW LOAN OFFER
    // ==========================================

    @Transactional
    public LoanOffer withdrawOffer(
            UUID staffId,
            UUID offerId) {

        // Only active operations or admin
        // accounts may withdraw loan offers.

        verifyActiveStaff(staffId);

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required");
        }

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

        // ==========================================
        // ACQUIRE APPLICATION LOCK FIRST
        // ==========================================

        applicationRepository
                .findByIdForUpdate(applicationId)
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Loan application not found"
                        )
                );

        // ==========================================
        // ACQUIRE OFFER LOCK SECOND
        // ==========================================

        LoanOffer offer =
                offerRepository
                        .findByIdForUpdate(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        entityManager.refresh(offer);

        if (!applicationId.equals(
                offer.getApplicationId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer application has changed");
        }

        // ==========================================
        // VALIDATE WITHDRAWAL ELIGIBILITY
        // ==========================================

        if (!offer.isDraft() && !offer.isIssued()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only draft or issued loan offers can be withdrawn");
        }

        // Withdrawal does not require an approved
        // application or an unexpired deadline.

        offer.withdraw();

        LoanOffer withdrawnOffer =
                offerRepository.saveAndFlush(offer);

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                withdrawnOffer.getId(),
                staffId,
                "WITHDRAWN"
        );

        auditRepository.saveAndFlush(audit);

        return withdrawnOffer;
    }

    // ==========================================
    // EXPIRE LOAN OFFER
    // ==========================================

    @Transactional
    public LoanOffer expireOffer(
            UUID staffId,
            UUID offerId) {

        // Manual expiration requires an active
        // operations or admin account.

        verifyActiveStaff(staffId);

        return expireOfferInternal(staffId, offerId);
    }

    // Internal automation only; never exposed through a REST endpoint.
    @Transactional
    public LoanOffer expireAutomatically(UUID offerId) {

        UserAccount actor = userAccountRepository
                .findById(SystemActorIdentity.ID)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Expiration system account not available"));

        if (!SystemActorIdentity.ROLE.equals(actor.getRole())
                || !SystemActorIdentity.EMAIL.equals(actor.getEmail())
                || !"ACTIVE".equals(actor.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Active expiration system account required");
        }

        return expireOfferInternal(SystemActorIdentity.ID, offerId);
    }

    private LoanOffer expireOfferInternal(UUID staffId, UUID offerId) {

        if (offerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Offer ID is required");
        }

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

        // ==========================================
        // ACQUIRE APPLICATION LOCK FIRST
        // ==========================================

        applicationRepository
                .findByIdForUpdate(applicationId)
                .orElseThrow(
                        () -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Loan application not found"
                        )
                );

        // ==========================================
        // ACQUIRE OFFER LOCK SECOND
        // ==========================================

        LoanOffer offer =
                offerRepository
                        .findByIdForUpdate(offerId)
                        .orElseThrow(
                                () -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Loan offer not found"
                                )
                        );

        entityManager.refresh(offer);

        if (!applicationId.equals(
                offer.getApplicationId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer application has changed");
        }

        // ==========================================
        // VALIDATE EXPIRATION ELIGIBILITY
        // ==========================================

        // Only issued offers may expire.
        //
        // Draft and terminal offers cannot undergo
        // an expiration transition.

        if (!offer.isIssued()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only issued loan offers can be expired");
        }

        // Validate the original persisted deadline
        // after acquiring both database locks.

        verifyExpirationDeadline(offer);

        // Expiration is independent of the current
        // application approval status.
        //
        // No financial terms, repayment schedules
        // or validity timestamps are modified.

        offer.expire();

        // ==========================================
        // PERSIST EXPIRATION
        // ==========================================

        LoanOffer expiredOffer =
                offerRepository.saveAndFlush(offer);

        // ==========================================
        // RECORD EXPIRATION AUDIT
        // ==========================================

        LoanOfferAudit audit = new LoanOfferAudit(
                UUID.randomUUID(),
                expiredOffer.getId(),
                staffId,
                "EXPIRED"
        );

        auditRepository.saveAndFlush(audit);

        // Status and audit insertion are atomic.
        //
        // Failure of either operation rolls back
        // the entire expiration transaction.

        return expiredOffer;
    }

    // ==========================================
    // ACCEPTANCE DEADLINE VERIFICATION
    // ==========================================

    private void verifyAcceptanceDeadline(
            LoanOffer offer) {

        OffsetDateTime expiresAt =
                offer.getExpiresAt();

        // Historical offers may not have a known
        // contractual expiration deadline.

        if (expiresAt == null) {

            return;
        }

        OffsetDateTime currentTime =
                currentDatabaseTime();

        if (validityPolicy.isExpired(
                expiresAt,
                currentTime)) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer acceptance deadline has expired"
            );
        }
    }

    // ==========================================
    // EXPIRATION DEADLINE VERIFICATION
    // ==========================================

    private void verifyExpirationDeadline(
            LoanOffer offer) {

        OffsetDateTime expiresAt =
                offer.getExpiresAt();

        // Never invent an expiration deadline for
        // a historical offer without one.

        if (expiresAt == null) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer has no expiration deadline"
            );
        }

        // Use actual PostgreSQL time after locking,
        // not the transaction-start timestamp.

        OffsetDateTime currentTime =
                currentDatabaseTime();

        // Expiration is allowed exactly at or
        // after the persisted contractual deadline.

        if (!validityPolicy.isExpired(
                expiresAt,
                currentTime)) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Loan offer expiration deadline has not been reached"
            );
        }
    }

    // ==========================================
    // DATABASE WALL CLOCK
    // ==========================================

    private OffsetDateTime currentDatabaseTime() {

        long epochMicros = ((Number) entityManager
                .createNativeQuery(
                        """
                        SELECT CAST(
                            EXTRACT(EPOCH FROM clock_timestamp())
                            * 1000000 AS BIGINT
                        )
                        """
                )
                .getSingleResult())
                .longValue();

        long epochSeconds =
                Math.floorDiv(
                        epochMicros,
                        1_000_000L
                );

        long remainingMicros =
                Math.floorMod(
                        epochMicros,
                        1_000_000L
                );

        return OffsetDateTime.ofInstant(
                Instant.ofEpochSecond(
                        epochSeconds,
                        remainingMicros * 1000L
                ),
                ZoneOffset.UTC
        );
    }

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
                new ArrayList<>(
                        calculatedSchedule.size()
                );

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

    // ==========================================
    // BORROWER AUTHORIZATION
    // ==========================================

    private void verifyActiveBorrower(UUID borrowerId) {

        if (borrowerId == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Borrower account is required");
        }

        UserAccount borrower =
                userAccountRepository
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
                    "Active borrower account required");
        }
    }
}
