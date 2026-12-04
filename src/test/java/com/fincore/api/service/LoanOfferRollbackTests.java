
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
class LoanOfferRollbackTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @MockitoSpyBean
    private LoanOfferAuditRepository auditRepository;

    @Test
    void auditInsertFailureRollsBackOfferCreation() {

        UUID borrowerId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();

        UserAccount borrower = new UserAccount(borrowerId);

        borrower.setEmail(
                "offer-rollback-borrower-"
                        + borrowerId + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "offer-rollback-staff-"
                        + staffId + "@example.com");

        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        try {

            // 1. Save committed setup records.

            userAccountRepository.saveAndFlush(borrower);
            userAccountRepository.saveAndFlush(staff);

            LoanApplication application =
                    new LoanApplication(applicationId);

            application.setBorrowerId(borrowerId);

            application.setRequestedAmount(
                    new BigDecimal("50000.00"));

            application.setRequestedTenureMonths(12);
            application.setPurpose("Offer rollback verification");
            application.setStatus("APPROVED");

            applicationRepository.saveAndFlush(application);

            // 2. Verify that no offer exists initially.

            assertTrue(
                    offerRepository
                            .findByApplicationIdOrderByVersionDesc(
                                    applicationId)
                            .isEmpty()
            );

            // 3. Simulate failure during audit persistence.

            doThrow(new DataIntegrityViolationException(
                    "Simulated offer audit insertion failure"))
                    .when(auditRepository)
                    .saveAndFlush(any(LoanOfferAudit.class));

            // 4. Attempt to create the offer.

            DataIntegrityViolationException exception =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            () -> offerService.createDraft(
                                    staffId,
                                    applicationId,
                                    new BigDecimal("50000.00"),
                                    new BigDecimal("12.0000"),
                                    12
                            )
                    );

            assertEquals(
                    "Simulated offer audit insertion failure",
                    exception.getMessage()
            );

            // 5. Verify audit persistence was attempted.

            verify(auditRepository, times(1))
                    .saveAndFlush(any(LoanOfferAudit.class));

            // 6. Verify that the offer transaction rolled back.

            assertTrue(
                    offerRepository
                            .findByApplicationIdOrderByVersionDesc(
                                    applicationId)
                            .isEmpty(),
                    "Offer must roll back when audit persistence fails"
            );

            // 7. Verify application status remains unchanged.

            LoanApplication savedApplication =
                    applicationRepository
                            .findById(applicationId)
                            .orElseThrow();

            assertEquals(
                    "APPROVED",
                    savedApplication.getStatus()
            );

        } finally {

            // Clean up in foreign-key dependency order.

            offerRepository.deleteAll(
                    offerRepository
                            .findByApplicationIdOrderByVersionDesc(
                                    applicationId)
            );

            applicationRepository.deleteById(applicationId);
            userAccountRepository.deleteById(staffId);
            userAccountRepository.deleteById(borrowerId);
        }
    }
}
