
package com.fincore.api.service;

import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanApplicationDecision;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationDecisionRepository;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;


import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanDecisionServiceTests {

    @Autowired
    private LoanDecisionService decisionService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private LoanApplicationRepository loanRepository;

    @Autowired
    private LoanApplicationDecisionRepository decisionRepository;

    private UserAccount createUser(String role, String status) {

        UserAccount user = new UserAccount(UUID.randomUUID());

        user.setEmail(
                "decision-test-" + UUID.randomUUID()
                        + "@example.com");

        user.setPasswordHash("test-password-hash");
        user.setRole(role);
        user.setStatus(status);

        return userAccountRepository.saveAndFlush(user);
    }

    private UUID createApplication(
            UUID borrowerId,
            String status) {

        LoanApplication application = new LoanApplication(UUID.randomUUID());

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(
                new BigDecimal("50000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Education");
        application.setStatus(status);

        return loanRepository.saveAndFlush(application).getId();
    }

    @Test
    void operationsStaffCanApproveApplication() {

        UserAccount staff = createUser("OPERATIONS", "ACTIVE");

        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        LoanApplicationResponse response = decisionService.recordDecision(
                staff.getId(),
                applicationId,
                "APPROVED",
                "Application meets prototype review criteria");

        assertEquals("APPROVED", response.status());

        LoanApplicationDecision audit = decisionRepository
                .findByApplicationId(applicationId)
                .orElseThrow();

        assertEquals("APPROVED", audit.getDecision());
        assertEquals(staff.getId(), audit.getDecidedBy());
        assertEquals(applicationId, audit.getApplicationId());

        assertEquals(
                "APPROVED",
                loanRepository.findById(applicationId)
                        .orElseThrow()
                        .getStatus());
    }

    @Test
    void adminCanRejectApplication() {

        UserAccount staff = createUser("ADMIN", "ACTIVE");

        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        decisionService.recordDecision(
                staff.getId(),
                applicationId,
                "REJECTED",
                "Incomplete prototype assessment information");

        LoanApplicationDecision audit = decisionRepository
                .findByApplicationId(applicationId)
                .orElseThrow();

        assertEquals("REJECTED", audit.getDecision());
        assertEquals(staff.getId(), audit.getDecidedBy());

        assertEquals(
                "REJECTED",
                loanRepository.findById(applicationId)
                        .orElseThrow()
                        .getStatus());
    }

    @Test
    void borrowerCannotRecordDecision() {

        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        borrower.getId(),
                        applicationId,
                        "APPROVED",
                        "Unauthorized approval attempt"));

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode());

        assertFalse(
                decisionRepository
                        .existsByApplicationId(applicationId));
    }

    @Test
    void submittedApplicationCannotBeApproved() {

        UserAccount staff = createUser("OPERATIONS", "ACTIVE");

        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "SUBMITTED");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        staff.getId(),
                        applicationId,
                        "APPROVED",
                        "Attempt to bypass review"));

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode());

        assertFalse(
                decisionRepository
                        .existsByApplicationId(applicationId));

        assertEquals(
                "SUBMITTED",
                loanRepository.findById(applicationId)
                        .orElseThrow()
                        .getStatus());
    }

    @Test
    void disabledStaffCannotRecordDecision() {

        UserAccount staff = createUser("OPERATIONS", "DISABLED");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        staff.getId(),
                        applicationId,
                        "APPROVED",
                        "Valid review explanation"));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertFalse(decisionRepository.existsByApplicationId(applicationId));
    }

    @Test
    void invalidDecisionValueIsRejected() {

        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        staff.getId(),
                        applicationId,
                        "DISBURSED",
                        "Invalid decision"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertFalse(decisionRepository.existsByApplicationId(applicationId));
    }

    @Test
    void blankDecisionReasonIsRejected() {

        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        staff.getId(),
                        applicationId,
                        "APPROVED",
                        "   "));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertFalse(decisionRepository.existsByApplicationId(applicationId));
    }

    @Test
    void applicationCannotReceiveSecondDecision() {

        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");

        UUID applicationId = createApplication(
                borrower.getId(), "UNDER_REVIEW");

        decisionService.recordDecision(
                staff.getId(),
                applicationId,
                "APPROVED",
                "Initial approval");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> decisionService.recordDecision(
                        staff.getId(),
                        applicationId,
                        "REJECTED",
                        "Attempted second decision"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());

        LoanApplicationDecision audit = decisionRepository
                .findByApplicationId(applicationId)
                .orElseThrow();

        assertEquals("APPROVED", audit.getDecision());
        assertEquals("Initial approval", audit.getReason());
    }

}
