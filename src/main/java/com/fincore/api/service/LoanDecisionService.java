
package com.fincore.api.service;

import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanApplicationDecision;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationDecisionRepository;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class LoanDecisionService {

    private final LoanApplicationRepository loanRepository;
    private final LoanApplicationDecisionRepository decisionRepository;
    private final UserAccountRepository userAccountRepository;

    public LoanDecisionService(
            LoanApplicationRepository loanRepository,
            LoanApplicationDecisionRepository decisionRepository,
            UserAccountRepository userAccountRepository) {

        this.loanRepository = loanRepository;
        this.decisionRepository = decisionRepository;
        this.userAccountRepository = userAccountRepository;
    }

    @Transactional
    public LoanApplicationResponse recordDecision(
            UUID staffId,
            UUID applicationId,
            String decision,
            String reason) {

        // 1. Verify staff permissions.
        verifyActiveStaff(staffId);

        // 2. Validate decision and explanation.
        if (!"APPROVED".equals(decision)
                && !"REJECTED".equals(decision)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Decision must be APPROVED or REJECTED"
            );
        }

        if (reason == null
                || reason.isBlank()
                || reason.length() > 1000) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Reason must contain 1 to 1000 characters"
            );
        }

        String normalizedReason = reason.trim();

        // 3. Atomically update application status.
        int updatedRows = loanRepository.recordFinalDecision(
                applicationId,
                decision
        );

        if (updatedRows == 0) {

            LoanApplication existing = loanRepository
                    .findById(applicationId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Loan application not found"
                    ));

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot record decision when status is "
                            + existing.getStatus()
            );
        }

        // 4. Insert the audit record.
        LoanApplicationDecision audit =
                new LoanApplicationDecision(
                        UUID.randomUUID(),
                        applicationId,
                        staffId,
                        decision,
                        normalizedReason
                );

        decisionRepository.saveAndFlush(audit);

        // 5. Return the updated application.
        LoanApplication updated = loanRepository
                .findById(applicationId)
                .orElseThrow();

        return new LoanApplicationResponse(
                updated.getId(),
                updated.getRequestedAmount(),
                updated.getRequestedTenureMonths(),
                updated.getPurpose(),
                updated.getStatus(),
                updated.getCreatedAt(),
                updated.getUpdatedAt()
        );
    }

    private void verifyActiveStaff(UUID staffId) {

        UserAccount staff = userAccountRepository
                .findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Staff account not available"
                ));

        boolean allowedRole =
                "OPERATIONS".equals(staff.getRole())
                || "ADMIN".equals(staff.getRole());

        if (!"ACTIVE".equals(staff.getStatus())
                || !allowedRole) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Active operations or admin account required"
            );
        }
    }
}
