
package com.fincore.api.service;

import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class LoanOperationsService {

    private final LoanApplicationRepository loanRepository;
    private final UserAccountRepository userAccountRepository;

    public LoanOperationsService(
            LoanApplicationRepository loanRepository,
            UserAccountRepository userAccountRepository) {

        this.loanRepository = loanRepository;
        this.userAccountRepository = userAccountRepository;
    }

    @Transactional(readOnly = true)
    public Page<LoanApplicationResponse> findSubmittedApplications(
            UUID staffId,
            Pageable pageable) {

        verifyActiveStaff(staffId);

        return loanRepository.findByStatus(
                "SUBMITTED",
                pageable).map(this::toResponse);
    }

    private void verifyActiveStaff(UUID staffId) {

        UserAccount staff = userAccountRepository
                .findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Staff account not available"));

        boolean allowedRole = "OPERATIONS".equals(staff.getRole())
                || "ADMIN".equals(staff.getRole());

        if (!"ACTIVE".equals(staff.getStatus())
                || !allowedRole) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Active operations or admin account required");
        }
    }

    private LoanApplicationResponse toResponse(
            LoanApplication application) {

        return new LoanApplicationResponse(
                application.getId(),
                application.getRequestedAmount(),
                application.getRequestedTenureMonths(),
                application.getPurpose(),
                application.getStatus(),
                application.getCreatedAt(),
                application.getUpdatedAt());
    }

    @Transactional
    public LoanApplicationResponse startReview(
            UUID staffId,
            UUID applicationId) {

        // Verify current account status and role.
        verifyActiveStaff(staffId);

        // Perform an atomic status transition.
        int updatedRows = loanRepository.startReview(applicationId);

        if (updatedRows == 1) {
            LoanApplication updated = loanRepository
                    .findById(applicationId)
                    .orElseThrow();

            return toResponse(updated);
        }

        // Determine why the update was rejected.
        LoanApplication existing = loanRepository
                .findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Loan application not found"));

        throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Cannot start review: application status is "
                        + existing.getStatus());
    }



    @Transactional(readOnly = true)
    public Page<LoanApplicationResponse> findApplicationsByStatus(
            UUID staffId,
            String status,
            Pageable pageable) {

        verifyActiveStaff(staffId);

        if (!isOperationsStatus(status)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported application status");
        }

        return loanRepository.findByStatus(status, pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public LoanApplicationResponse findApplicationById(
            UUID staffId,
            UUID applicationId) {

        verifyActiveStaff(staffId);

        LoanApplication application = loanRepository
                .findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Loan application not found"));

        if (!isOperationsStatus(application.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Loan application not found");
        }

        return toResponse(application);
    }

    private boolean isOperationsStatus(String status) {
        return "SUBMITTED".equals(status)
                || "UNDER_REVIEW".equals(status)
                || "APPROVED".equals(status)
                || "REJECTED".equals(status);
    }

}
