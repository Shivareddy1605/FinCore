
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.entity.LoanApplicationDecision;
import com.fincore.api.repository.LoanApplicationDecisionRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanApplicationConcurrencyTests {

        @Autowired
        private LoanApplicationService loanService;

        @Autowired
        private LoanApplicationRepository loanRepository;

        @Autowired
        private UserAccountRepository userAccountRepository;

        @Autowired
        private LoanOperationsService loanOperationsService;

        @Autowired
        private LoanDecisionService loanDecisionService;

        @Autowired
        private LoanApplicationDecisionRepository decisionRepository;

        @Test
        void concurrentSubmissionsAllowOnlyOneSuccess()
                        throws Exception {

                UUID borrowerId = UUID.randomUUID();
                UUID applicationId = UUID.randomUUID();

                UserAccount user = new UserAccount(borrowerId);
                user.setEmail(
                                "concurrent-loan-" + UUID.randomUUID()
                                                + "@example.com");
                user.setPasswordHash("test-password-hash");
                user.setRole("BORROWER");
                user.setStatus("ACTIVE");

                userAccountRepository.saveAndFlush(user);

                LoanApplication application = new LoanApplication(applicationId);

                application.setBorrowerId(borrowerId);
                application.setRequestedAmount(
                                new BigDecimal("50000.00"));
                application.setRequestedTenureMonths(12);
                application.setPurpose("Education");
                application.setStatus("DRAFT");

                loanRepository.saveAndFlush(application);

                ExecutorService executor = Executors.newFixedThreadPool(2);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try {
                        Callable<Integer> task = () -> {

                                ready.countDown();
                                start.await();

                                try {
                                        loanService.submit(
                                                        borrowerId,
                                                        applicationId);

                                        return 200;

                                } catch (ResponseStatusException exception) {

                                        if (exception.getStatusCode()
                                                        .equals(HttpStatus.CONFLICT)) {
                                                return 409;
                                        }

                                        throw exception;
                                }
                        };

                        Future<Integer> first = executor.submit(task);
                        Future<Integer> second = executor.submit(task);

                        assertTrue(
                                        ready.await(5, TimeUnit.SECONDS),
                                        "Both workers must be ready");

                        start.countDown();

                        List<Integer> results = List.of(
                                        first.get(10, TimeUnit.SECONDS),
                                        second.get(10, TimeUnit.SECONDS));

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 200)
                                                        .count());

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 409)
                                                        .count());

                        LoanApplication saved = loanRepository
                                        .findById(applicationId)
                                        .orElseThrow();

                        assertEquals("SUBMITTED", saved.getStatus());

                } finally {
                        start.countDown();
                        executor.shutdownNow();

                        loanRepository.deleteById(applicationId);
                        userAccountRepository.deleteById(borrowerId);
                }
        }

        @Test
        void concurrentEditAndSubmissionPreserveFinalApplication()
                        throws Exception {

                UUID borrowerId = UUID.randomUUID();
                UUID applicationId = UUID.randomUUID();

                UserAccount user = new UserAccount(borrowerId);
                user.setEmail(
                                "edit-race-" + UUID.randomUUID() + "@example.com");
                user.setPasswordHash("test-password-hash");
                user.setRole("BORROWER");
                user.setStatus("ACTIVE");

                userAccountRepository.saveAndFlush(user);

                LoanApplication application = new LoanApplication(applicationId);

                application.setBorrowerId(borrowerId);
                application.setRequestedAmount(
                                new BigDecimal("50000.00"));
                application.setRequestedTenureMonths(12);
                application.setPurpose("Education");
                application.setStatus("DRAFT");

                loanRepository.saveAndFlush(application);

                ExecutorService executor = Executors.newFixedThreadPool(2);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try {
                        Callable<String> editTask = () -> {
                                ready.countDown();
                                start.await();

                                try {
                                        loanService.updateDraft(
                                                        borrowerId,
                                                        applicationId,
                                                        new com.fincore.api.dto.UpdateLoanApplicationRequest(
                                                                        new BigDecimal("75000.00"),
                                                                        null,
                                                                        null));

                                        return "EDITED";

                                } catch (ResponseStatusException exception) {

                                        if (exception.getStatusCode()
                                                        .equals(HttpStatus.CONFLICT)) {
                                                return "CONFLICT";
                                        }

                                        throw exception;
                                }
                        };

                        Callable<String> submitTask = () -> {
                                ready.countDown();
                                start.await();

                                loanService.submit(borrowerId, applicationId);
                                return "SUBMITTED";
                        };

                        Future<String> edit = executor.submit(editTask);
                        Future<String> submit = executor.submit(submitTask);

                        assertTrue(
                                        ready.await(5, TimeUnit.SECONDS),
                                        "Both workers must be ready");

                        start.countDown();

                        String editResult = edit.get(10, TimeUnit.SECONDS);
                        String submitResult = submit.get(10, TimeUnit.SECONDS);

                        assertEquals("SUBMITTED", submitResult);

                        assertTrue(
                                        editResult.equals("EDITED")
                                                        || editResult.equals("CONFLICT"));

                        LoanApplication saved = loanRepository
                                        .findById(applicationId)
                                        .orElseThrow();

                        assertEquals("SUBMITTED", saved.getStatus());

                        if (editResult.equals("EDITED")) {
                                assertEquals(
                                                0,
                                                new BigDecimal("75000.00")
                                                                .compareTo(saved.getRequestedAmount()));
                        } else {
                                assertEquals(
                                                0,
                                                new BigDecimal("50000.00")
                                                                .compareTo(saved.getRequestedAmount()));
                        }

                } finally {
                        start.countDown();
                        executor.shutdownNow();

                        loanRepository.deleteById(applicationId);
                        userAccountRepository.deleteById(borrowerId);
                }
        }

        @Test
        void concurrentReviewRequestsAllowOnlyOneSuccess()
                        throws Exception {

                UUID borrowerId = UUID.randomUUID();
                UUID staffId = UUID.randomUUID();
                UUID applicationId = UUID.randomUUID();

                UserAccount borrower = new UserAccount(borrowerId);
                borrower.setEmail(
                                "review-borrower-" + UUID.randomUUID()
                                                + "@example.com");
                borrower.setPasswordHash("test-password-hash");
                borrower.setRole("BORROWER");
                borrower.setStatus("ACTIVE");

                UserAccount staff = new UserAccount(staffId);
                staff.setEmail(
                                "review-staff-" + UUID.randomUUID()
                                                + "@example.com");
                staff.setPasswordHash("test-password-hash");
                staff.setRole("OPERATIONS");
                staff.setStatus("ACTIVE");

                userAccountRepository.saveAndFlush(borrower);
                userAccountRepository.saveAndFlush(staff);

                LoanApplication application = new LoanApplication(applicationId);

                application.setBorrowerId(borrowerId);
                application.setRequestedAmount(
                                new BigDecimal("50000.00"));
                application.setRequestedTenureMonths(12);
                application.setPurpose("Education");
                application.setStatus("SUBMITTED");

                loanRepository.saveAndFlush(application);

                ExecutorService executor = Executors.newFixedThreadPool(2);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try {
                        Callable<Integer> task = () -> {
                                ready.countDown();
                                start.await();

                                try {
                                        loanOperationsService.startReview(
                                                        staffId,
                                                        applicationId);

                                        return 200;

                                } catch (ResponseStatusException exception) {
                                        if (exception.getStatusCode()
                                                        .equals(HttpStatus.CONFLICT)) {
                                                return 409;
                                        }
                                        throw exception;
                                }
                        };

                        Future<Integer> first = executor.submit(task);
                        Future<Integer> second = executor.submit(task);

                        assertTrue(ready.await(5, TimeUnit.SECONDS));
                        start.countDown();

                        List<Integer> results = List.of(
                                        first.get(10, TimeUnit.SECONDS),
                                        second.get(10, TimeUnit.SECONDS));

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 200)
                                                        .count());

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 409)
                                                        .count());

                        LoanApplication saved = loanRepository
                                        .findById(applicationId)
                                        .orElseThrow();

                        assertEquals("UNDER_REVIEW", saved.getStatus());

                } finally {
                        start.countDown();
                        executor.shutdownNow();

                        loanRepository.deleteById(applicationId);
                        userAccountRepository.deleteById(staffId);
                        userAccountRepository.deleteById(borrowerId);
                }
        }

        @Test
        void concurrentCancellationsAllowOnlyOneSuccess()
                        throws Exception {

                UUID borrowerId = UUID.randomUUID();
                UUID applicationId = UUID.randomUUID();

                UserAccount borrower = new UserAccount(borrowerId);
                borrower.setEmail(
                                "cancel-race-" + UUID.randomUUID()
                                                + "@example.com");
                borrower.setPasswordHash("test-password-hash");
                borrower.setRole("BORROWER");
                borrower.setStatus("ACTIVE");

                userAccountRepository.saveAndFlush(borrower);

                LoanApplication application = new LoanApplication(applicationId);

                application.setBorrowerId(borrowerId);
                application.setRequestedAmount(
                                new BigDecimal("50000.00"));
                application.setRequestedTenureMonths(12);
                application.setPurpose("Education");
                application.setStatus("DRAFT");

                loanRepository.saveAndFlush(application);

                ExecutorService executor = Executors.newFixedThreadPool(2);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try {

                        Callable<Integer> task = () -> {
                                ready.countDown();
                                start.await();

                                try {
                                        loanService.cancel(borrowerId, applicationId);
                                        return 200;

                                } catch (ResponseStatusException exception) {
                                        if (exception.getStatusCode()
                                                        .equals(HttpStatus.CONFLICT)) {
                                                return 409;
                                        }

                                        throw exception;
                                }
                        };

                        Future<Integer> first = executor.submit(task);
                        Future<Integer> second = executor.submit(task);

                        assertTrue(
                                        ready.await(5, TimeUnit.SECONDS),
                                        "Both workers must be ready");

                        start.countDown();

                        List<Integer> results = List.of(
                                        first.get(10, TimeUnit.SECONDS),
                                        second.get(10, TimeUnit.SECONDS));

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 200)
                                                        .count());

                        assertEquals(
                                        1,
                                        results.stream()
                                                        .filter(code -> code == 409)
                                                        .count());

                        LoanApplication saved = loanRepository
                                        .findById(applicationId)
                                        .orElseThrow();

                        assertEquals("CANCELLED", saved.getStatus());

                        assertEquals(
                                        0,
                                        new BigDecimal("50000.00")
                                                        .compareTo(saved.getRequestedAmount()));

                } finally {
                        start.countDown();
                        executor.shutdownNow();

                        loanRepository.deleteById(applicationId);
                        userAccountRepository.deleteById(borrowerId);
                }
        }

@Test
void concurrentApprovalAndRejectionAllowOnlyOneDecision()
        throws Exception {

    UUID borrowerId = UUID.randomUUID();
    UUID staffId = UUID.randomUUID();
    UUID applicationId = UUID.randomUUID();

    UserAccount borrower = new UserAccount(borrowerId);
    borrower.setEmail(
            "decision-borrower-" + UUID.randomUUID()
                    + "@example.com");
    borrower.setPasswordHash("test-password-hash");
    borrower.setRole("BORROWER");
    borrower.setStatus("ACTIVE");

    UserAccount staff = new UserAccount(staffId);
    staff.setEmail(
            "decision-staff-" + UUID.randomUUID()
                    + "@example.com");
    staff.setPasswordHash("test-password-hash");
    staff.setRole("OPERATIONS");
    staff.setStatus("ACTIVE");

    userAccountRepository.saveAndFlush(borrower);
    userAccountRepository.saveAndFlush(staff);

    LoanApplication application =
            new LoanApplication(applicationId);

    application.setBorrowerId(borrowerId);
    application.setRequestedAmount(
            new BigDecimal("50000.00"));
    application.setRequestedTenureMonths(12);
    application.setPurpose("Concurrency verification");
    application.setStatus("UNDER_REVIEW");

    loanRepository.saveAndFlush(application);

    ExecutorService executor =
            Executors.newFixedThreadPool(2);

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);

    try {
        Callable<String> approve = () -> {
            ready.countDown();
            start.await();

            try {
                loanDecisionService.recordDecision(
                        staffId,
                        applicationId,
                        "APPROVED",
                        "Approved after review"
                );
                return "APPROVED";

            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode()
                        .equals(HttpStatus.CONFLICT)) {
                    return "CONFLICT";
                }
                throw exception;
            }
        };

        Callable<String> reject = () -> {
            ready.countDown();
            start.await();

            try {
                loanDecisionService.recordDecision(
                        staffId,
                        applicationId,
                        "REJECTED",
                        "Rejected after review"
                );
                return "REJECTED";

            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode()
                        .equals(HttpStatus.CONFLICT)) {
                    return "CONFLICT";
                }
                throw exception;
            }
        };

        Future<String> first = executor.submit(approve);
        Future<String> second = executor.submit(reject);

        assertTrue(
                ready.await(5, TimeUnit.SECONDS),
                "Both workers must be ready"
        );

        start.countDown();

        String firstResult = first.get(10, TimeUnit.SECONDS);
        String secondResult = second.get(10, TimeUnit.SECONDS);

        assertEquals(
                1,
                List.of(firstResult, secondResult)
                        .stream()
                        .filter("CONFLICT"::equals)
                        .count()
        );

        LoanApplication saved = loanRepository
                .findById(applicationId)
                .orElseThrow();

        LoanApplicationDecision audit =
                decisionRepository
                        .findByApplicationId(applicationId)
                        .orElseThrow();

        String winningDecision =
                "CONFLICT".equals(firstResult)
                        ? secondResult
                        : firstResult;

        assertTrue(
                "APPROVED".equals(winningDecision)
                        || "REJECTED".equals(winningDecision)
        );

        assertEquals(winningDecision, saved.getStatus());
        assertEquals(winningDecision, audit.getDecision());
        assertEquals(staffId, audit.getDecidedBy());
        assertEquals(applicationId, audit.getApplicationId());

    } finally {
        start.countDown();
        executor.shutdownNow();

        decisionRepository.findByApplicationId(applicationId)
                .ifPresent(decisionRepository::delete);

        loanRepository.deleteById(applicationId);
        userAccountRepository.deleteById(staffId);
        userAccountRepository.deleteById(borrowerId);
    }
}


}
