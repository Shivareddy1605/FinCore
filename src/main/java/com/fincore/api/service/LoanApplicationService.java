
package com.fincore.api.service;

import com.fincore.api.dto.CreateLoanApplicationRequest;
import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.dto.UpdateLoanApplicationRequest;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class LoanApplicationService {

        private final LoanApplicationRepository loanRepository;
        private final UserAccountRepository userAccountRepository;

        public LoanApplicationService(
                        LoanApplicationRepository loanRepository,
                        UserAccountRepository userAccountRepository) {

                this.loanRepository = loanRepository;
                this.userAccountRepository = userAccountRepository;
        }

        @Transactional
        public LoanApplicationResponse create(
                        UUID borrowerId,
                        CreateLoanApplicationRequest request) {

                verifyActiveBorrower(borrowerId);

                LoanApplication application = new LoanApplication(UUID.randomUUID());

                application.setBorrowerId(borrowerId);
                application.setRequestedAmount(request.requestedAmount());
                application.setRequestedTenureMonths(
                                request.requestedTenureMonths());
                application.setPurpose(request.purpose().trim());
                application.setStatus("DRAFT");

                LoanApplication saved = loanRepository.saveAndFlush(application);

                return toResponse(saved);
        }

        @Transactional(readOnly = true)
        public List<LoanApplicationResponse> findMine(
                        UUID borrowerId) {

                verifyActiveBorrower(borrowerId);

                return loanRepository.findByBorrowerId(borrowerId)
                                .stream()
                                .map(this::toResponse)
                                .toList();
        }

        @Transactional(readOnly = true)
        public LoanApplicationResponse findMineById(
                        UUID borrowerId,
                        UUID applicationId) {

                verifyActiveBorrower(borrowerId);

                LoanApplication application = loanRepository
                                .findByIdAndBorrowerId(applicationId, borrowerId)
                                .orElseThrow(() -> new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Loan application not found"));

                return toResponse(application);
        }

        @Transactional
        public LoanApplicationResponse submit(
                        UUID borrowerId,
                        UUID applicationId) {

                verifyActiveBorrower(borrowerId);

                int updatedRows = loanRepository.submitDraft(
                                applicationId,
                                borrowerId);

                if (updatedRows == 1) {

                        LoanApplication application = loanRepository
                                        .findByIdAndBorrowerId(applicationId, borrowerId)
                                        .orElseThrow();

                        return toResponse(application);
                }

                loanRepository.findByIdAndBorrowerId(
                                applicationId,
                                borrowerId)
                                .orElseThrow(() -> new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Loan application not found"));

                throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Only DRAFT applications can be submitted");
        }

        @Transactional
        public LoanApplicationResponse updateDraft(
                        UUID borrowerId,
                        UUID applicationId,
                        UpdateLoanApplicationRequest request) {

                verifyActiveBorrower(borrowerId);

                if (request.requestedAmount() == null
                                && request.requestedTenureMonths() == null
                                && request.purpose() == null) {

                        throw new ResponseStatusException(
                                        HttpStatus.BAD_REQUEST,
                                        "At least one field must be provided");
                }

                String purpose = request.purpose() == null
                                ? null
                                : request.purpose().trim();

                int updatedRows = loanRepository.updateDraft(
                                applicationId,
                                borrowerId,
                                request.requestedAmount(),
                                request.requestedTenureMonths(),
                                purpose);

                if (updatedRows == 1) {

                        LoanApplication updated = loanRepository
                                        .findByIdAndBorrowerId(
                                                        applicationId,
                                                        borrowerId)
                                        .orElseThrow();

                        return toResponse(updated);
                }

                loanRepository.findByIdAndBorrowerId(
                                applicationId,
                                borrowerId)
                                .orElseThrow(() -> new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Loan application not found"));

                throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Only DRAFT applications can be edited");
        }

        @Transactional
        public LoanApplicationResponse cancel(
                        UUID borrowerId,
                        UUID applicationId) {

                verifyActiveBorrower(borrowerId);

                int updatedRows = loanRepository.cancelApplication(
                                applicationId,
                                borrowerId);

                if (updatedRows == 1) {

                        LoanApplication application = loanRepository
                                        .findByIdAndBorrowerId(applicationId, borrowerId)
                                        .orElseThrow();

                        return toResponse(application);
                }

                loanRepository.findByIdAndBorrowerId(
                                applicationId,
                                borrowerId).orElseThrow(
                                                () -> new ResponseStatusException(
                                                                HttpStatus.NOT_FOUND,
                                                                "Loan application not found"));

                throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Only DRAFT or SUBMITTED applications can be cancelled");
        }

        private void verifyActiveBorrower(UUID borrowerId) {

                UserAccount user = userAccountRepository
                                .findById(borrowerId)
                                .orElseThrow(() -> new ResponseStatusException(
                                                HttpStatus.FORBIDDEN,
                                                "Borrower account is not available"));

                if (!"ACTIVE".equals(user.getStatus())
                                || !"BORROWER".equals(user.getRole())) {

                        throw new ResponseStatusException(
                                        HttpStatus.FORBIDDEN,
                                        "Active borrower account required");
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
}
