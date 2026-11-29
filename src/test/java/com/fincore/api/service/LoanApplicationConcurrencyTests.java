
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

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

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(
                new BigDecimal("50000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Education");
        application.setStatus("DRAFT");

        loanRepository.saveAndFlush(application);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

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
                    second.get(10, TimeUnit.SECONDS)
            );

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
}
