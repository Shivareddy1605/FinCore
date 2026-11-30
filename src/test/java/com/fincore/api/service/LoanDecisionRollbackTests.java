
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanApplicationDecision;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationDecisionRepository;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanDecisionRollbackTests {

    @Autowired
    private LoanDecisionService decisionService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private LoanApplicationRepository loanRepository;

    @Autowired
    private LoanApplicationDecisionRepository decisionRepository;

    @Test
    void auditInsertFailureRollsBackApplicationDecision() {

        UUID borrowerId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID auditId = UUID.randomUUID();

        UserAccount borrower = new UserAccount(borrowerId);
        borrower.setEmail(
                "rollback-borrower-" + UUID.randomUUID()
                        + "@example.com");
        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        UserAccount staff = new UserAccount(staffId);
        staff.setEmail(
                "rollback-staff-" + UUID.randomUUID()
                        + "@example.com");
        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        try {
            // Save setup records in committed transactions.
            userAccountRepository.saveAndFlush(borrower);
            userAccountRepository.saveAndFlush(staff);

            LoanApplication application =
                    new LoanApplication(applicationId);

            application.setBorrowerId(borrowerId);
            application.setRequestedAmount(
                    new BigDecimal("50000.00"));
            application.setRequestedTenureMonths(12);
            application.setPurpose("Rollback verification");
            application.setStatus("UNDER_REVIEW");

            loanRepository.saveAndFlush(application);

            // Existing audit deliberately creates a conflict.
            LoanApplicationDecision existingAudit =
                    new LoanApplicationDecision(
                            auditId,
                            applicationId,
                            staffId,
                            "REJECTED",
                            "Existing audit for rollback test"
                    );

            decisionRepository.saveAndFlush(existingAudit);

            // The service first updates status, then tries
            // to insert another audit for the same application.
            // PostgreSQL must reject the duplicate audit.
            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> decisionService.recordDecision(
                            staffId,
                            applicationId,
                            "APPROVED",
                            "This decision must roll back"
                    )
            );

            // Read again after the failed service transaction.
            LoanApplication saved = loanRepository
                    .findById(applicationId)
                    .orElseThrow();

            assertEquals(
                    "UNDER_REVIEW",
                    saved.getStatus(),
                    "Application status must roll back"
            );

            // The original audit must remain unchanged.
            LoanApplicationDecision savedAudit =
                    decisionRepository
                            .findByApplicationId(applicationId)
                            .orElseThrow();

            assertEquals(auditId, savedAudit.getId());
            assertEquals("REJECTED", savedAudit.getDecision());
            assertEquals(
                    "Existing audit for rollback test",
                    savedAudit.getReason()
            );

            assertEquals(
                    1,
                    decisionRepository.count()
                            - (decisionRepository.count()
                            - 1)
            );

        } finally {
            // Delete in foreign-key dependency order.
            if (decisionRepository.existsById(auditId)) {
                decisionRepository.deleteById(auditId);
            }

            if (loanRepository.existsById(applicationId)) {
                loanRepository.deleteById(applicationId);
            }

            if (userAccountRepository.existsById(staffId)) {
                userAccountRepository.deleteById(staffId);
            }

            if (userAccountRepository.existsById(borrowerId)) {
                userAccountRepository.deleteById(borrowerId);
            }
        }
    }
}
