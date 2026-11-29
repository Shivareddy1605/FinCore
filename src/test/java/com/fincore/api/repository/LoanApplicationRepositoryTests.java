
package com.fincore.api.repository;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanApplicationRepositoryTests {

    @Autowired
    private LoanApplicationRepository loanRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    private UUID createBorrower() {

        UserAccount user = new UserAccount(UUID.randomUUID());

        user.setEmail(
                "loan-test-" + UUID.randomUUID() + "@example.com");

        user.setPasswordHash("test-password-hash");
        user.setRole("BORROWER");
        user.setStatus("ACTIVE");

        return userAccountRepository.saveAndFlush(user).getId();
    }

    private LoanApplication createApplication(
            UUID borrowerId,
            BigDecimal amount) {

        LoanApplication application =
                new LoanApplication(UUID.randomUUID());

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(amount);
        application.setRequestedTenureMonths(24);
        application.setPurpose("Education");
        application.setStatus("DRAFT");

        return application;
    }

    @Test
    void savesLoanApplicationWithExactAmount() {

        UUID borrowerId = createBorrower();

        BigDecimal amount = new BigDecimal("125000.75");

        LoanApplication application =
                createApplication(borrowerId, amount);

        loanRepository.saveAndFlush(application);

        LoanApplication saved = loanRepository
                .findById(application.getId())
                .orElseThrow();

        assertEquals(borrowerId, saved.getBorrowerId());

        assertEquals(
                0,
                amount.compareTo(saved.getRequestedAmount()));

        assertEquals(24, saved.getRequestedTenureMonths());
        assertEquals("Education", saved.getPurpose());
        assertEquals("DRAFT", saved.getStatus());

        assertNotNull(saved.getCreatedAt());
        assertNotNull(saved.getUpdatedAt());
    }

    @Test
    void borrowerCanOnlyQueryTheirOwnApplications() {

        UUID borrowerA = createBorrower();
        UUID borrowerB = createBorrower();

        LoanApplication applicationA =
                createApplication(
                        borrowerA,
                        new BigDecimal("50000.00"));

        LoanApplication applicationB =
                createApplication(
                        borrowerB,
                        new BigDecimal("75000.00"));

        loanRepository.saveAndFlush(applicationA);
        loanRepository.saveAndFlush(applicationB);

        List<LoanApplication> results =
                loanRepository.findByBorrowerId(borrowerA);

        assertEquals(1, results.size());
        assertEquals(applicationA.getId(), results.get(0).getId());

        assertTrue(loanRepository
                .findByIdAndBorrowerId(
                        applicationA.getId(),
                        borrowerA)
                .isPresent());

        assertTrue(loanRepository
                .findByIdAndBorrowerId(
                        applicationB.getId(),
                        borrowerA)
                .isEmpty());
    }

    @Test
    void databaseRejectsZeroLoanAmount() {

        UUID borrowerId = createBorrower();

        LoanApplication application =
                createApplication(
                        borrowerId,
                        new BigDecimal("0.00"));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> loanRepository.saveAndFlush(application));
    }
}
