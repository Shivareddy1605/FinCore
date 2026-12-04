
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class LoanOfferConcurrencyTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private LoanOfferAuditRepository auditRepository;

    @Test
    void concurrentOffersReceiveUniqueVersions()
            throws Exception {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            // Create authorized staff account.
            UserAccount staff = new UserAccount(staffId);

            staff.setEmail(
                    "concurrent-staff-"
                            + UUID.randomUUID()
                            + "@example.com");

            staff.setPasswordHash("test-password-hash");
            staff.setRole("OPERATIONS");
            staff.setStatus("ACTIVE");

            userRepository.saveAndFlush(staff);

            // Create borrower account.
            UserAccount borrower =
                    new UserAccount(borrowerId);

            borrower.setEmail(
                    "offer-concurrency-"
                            + UUID.randomUUID()
                            + "@example.com");

            borrower.setPasswordHash("test-password-hash");
            borrower.setRole("BORROWER");
            borrower.setStatus("ACTIVE");

            userRepository.saveAndFlush(borrower);

            // Create approved loan application.
            LoanApplication application =
                    new LoanApplication(applicationId);

            application.setBorrowerId(borrowerId);

            application.setRequestedAmount(
                    new BigDecimal("100000.00"));

            application.setRequestedTenureMonths(12);
            application.setPurpose("Concurrent offer test");
            application.setStatus("APPROVED");

            applicationRepository.saveAndFlush(application);

            // Prepare concurrent offer creation requests.
            Callable<LoanOffer> task = () -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Start signal timed out");
                }

                return offerService.createDraft(
                        staffId,
                        applicationId,
                        new BigDecimal("100000.00"),
                        new BigDecimal("12.0000"),
                        12
                );
            };

            Future<LoanOffer> first =
                    executor.submit(task);

            Future<LoanOffer> second =
                    executor.submit(task);

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS));

            // Release both requests.
            start.countDown();

            LoanOffer offer1 =
                    first.get(20, TimeUnit.SECONDS);

            LoanOffer offer2 =
                    second.get(20, TimeUnit.SECONDS);

            // Verify unique offer IDs.
            assertNotEquals(
                    offer1.getId(),
                    offer2.getId());

            // Verify unique offer versions.
            assertNotEquals(
                    offer1.getVersion(),
                    offer2.getVersion());

            assertEquals(
                    Set.of(1, 2),
                    Set.of(
                            offer1.getVersion(),
                            offer2.getVersion()
                    )
            );

            // Verify both offers remain in DRAFT.
            assertEquals("DRAFT", offer1.getStatus());
            assertEquals("DRAFT", offer2.getStatus());

            // Verify both offers exist in PostgreSQL.
            assertEquals(
                    2,
                    offerRepository
                            .findByApplicationIdOrderByVersionDesc(
                                    applicationId)
                            .size()
            );

            // Retrieve audit records for both offers.
            List<LoanOfferAudit> firstAudit =
                    auditRepository
                            .findByOfferIdOrderByPerformedAtDesc(
                                    offer1.getId());

            List<LoanOfferAudit> secondAudit =
                    auditRepository
                            .findByOfferIdOrderByPerformedAtDesc(
                                    offer2.getId());

            // Verify exactly one audit per offer.
            assertEquals(1, firstAudit.size());
            assertEquals(1, secondAudit.size());

            // Verify correct staff identity.
            assertEquals(
                    staffId,
                    firstAudit.get(0).getPerformedBy());

            assertEquals(
                    staffId,
                    secondAudit.get(0).getPerformedBy());

            // Verify correct audit action.
            assertEquals(
                    "DRAFT_CREATED",
                    firstAudit.get(0).getAction());

            assertEquals(
                    "DRAFT_CREATED",
                    secondAudit.get(0).getAction());

            // Verify correct offer references.
            assertEquals(
                    offer1.getId(),
                    firstAudit.get(0).getOfferId());

            assertEquals(
                    offer2.getId(),
                    secondAudit.get(0).getOfferId());

            // Verify audit timestamps.
            assertNotNull(
                    firstAudit.get(0).getPerformedAt());

            assertNotNull(
                    secondAudit.get(0).getPerformedAt());

            // Verify unique audit IDs.
            assertNotEquals(
                    firstAudit.get(0).getId(),
                    secondAudit.get(0).getId());

        } finally {

            // Release waiting workers if setup fails.
            start.countDown();

            // Shut down the executor safely.
            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Workers did not terminate safely");
            }

            /*
             * V11 enforces database-level immutability
             * for loan offer audit records.
             *
             * Audit records cannot be updated, deleted,
             * or truncated through ordinary SQL operations.
             *
             * Preserve committed audit records and their
             * associated loan offers, applications and users.
             *
             * Each test execution uses unique UUIDs to
             * prevent conflicts with previous executions.
             *
             * TODO: Introduce disposable test databases
             * for complete test data isolation.
             */
        }
    }
}
