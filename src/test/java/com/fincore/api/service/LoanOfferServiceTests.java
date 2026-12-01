
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.repository.LoanOfferAuditRepository;
import java.util.List;


import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferServiceTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private EntityManager entityManager;

    private UUID staffId;

    @Autowired
private LoanOfferAuditRepository auditRepository;

    @BeforeEach
    void createAuthorizedStaff() {

        staffId = UUID.randomUUID();

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "offer-staff-" + UUID.randomUUID()
                        + "@example.com");

        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        userRepository.saveAndFlush(staff);
    }

    private UUID createApplication(String status) {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();

        UserAccount borrower = new UserAccount(borrowerId);

        borrower.setEmail(
                "offer-test-" + UUID.randomUUID()
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(
                new BigDecimal("100000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Loan offer test");
        application.setStatus(status);

        applicationRepository.saveAndFlush(application);

        return applicationId;
    }

    @Test
    void createsSequentialOfferVersions() {

        UUID applicationId =
                createApplication("APPROVED");

        LoanOffer first = offerService.createDraft(
                staffId,
                applicationId,
                new BigDecimal("100000.00"),
                new BigDecimal("12.0000"),
                12
        );

        LoanOffer second = offerService.createDraft(
                staffId,
                applicationId,
                new BigDecimal("100000.00"),
                new BigDecimal("11.0000"),
                12
        );

        assertEquals(1, first.getVersion());
        assertEquals(2, second.getVersion());

        assertEquals("DRAFT", first.getStatus());
        assertEquals("DRAFT", second.getStatus());

        assertNotEquals(first.getId(), second.getId());

        assertEquals(applicationId, first.getApplicationId());
        assertEquals(applicationId, second.getApplicationId());
    }

    @Test
    void rejectsOfferForUnapprovedApplication() {

        UUID applicationId =
                createApplication("REJECTED");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> offerService.createDraft(
                        staffId,
                        applicationId,
                        new BigDecimal("100000.00"),
                        new BigDecimal("12.0000"),
                        12
                )
        );

        assertEquals(
                409,
                exception.getStatusCode().value()
        );
    }

    @Test
    void automaticallyCalculatesFinancialTerms() {

        UUID applicationId =
                createApplication("APPROVED");

        LoanOffer offer = offerService.createDraft(
                staffId,
                applicationId,
                new BigDecimal("10000.00"),
                new BigDecimal("12.0000"),
                2
        );

        assertEquals(
                new BigDecimal("10000.00"),
                offer.getPrincipalAmount()
        );

        assertEquals(
                new BigDecimal("150.25"),
                offer.getTotalInterest()
        );

        assertEquals(
                new BigDecimal("10150.25"),
                offer.getTotalRepayment()
        );

        assertEquals("DRAFT", offer.getStatus());
    }

    @Test
    void rejectsInvalidFinancialTerms() {

        UUID applicationId =
                createApplication("APPROVED");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> offerService.createDraft(
                        staffId,
                        applicationId,
                        new BigDecimal("-10000.00"),
                        new BigDecimal("12.0000"),
                        12
                )
        );

        assertEquals(
                400,
                exception.getStatusCode().value()
        );
    }

    @Test
    void persistsAccurateFinancialValues() {

        UUID applicationId =
                createApplication("APPROVED");

        LoanOffer created = offerService.createDraft(
                staffId,
                applicationId,
                new BigDecimal("10000.00"),
                new BigDecimal("12.0000"),
                2
        );

        UUID offerId = created.getId();

        entityManager.flush();
        entityManager.clear();

        LoanOffer persisted = offerRepository
                .findById(offerId)
                .orElseThrow();

        assertEquals(
                applicationId,
                persisted.getApplicationId()
        );

        assertEquals(
                new BigDecimal("10000.00"),
                persisted.getPrincipalAmount()
        );

        assertEquals(
                new BigDecimal("12.0000"),
                persisted.getAnnualInterestRate()
        );

        assertEquals(
                2,
                persisted.getTenureMonths()
        );

        assertEquals(
                new BigDecimal("150.25"),
                persisted.getTotalInterest()
        );

        assertEquals(
                new BigDecimal("10150.25"),
                persisted.getTotalRepayment()
        );

        assertEquals(1, persisted.getVersion());

        assertEquals("DRAFT", persisted.getStatus());

        assertNotNull(persisted.getCreatedAt());
    }

private UUID createTestAccount(
        String role,
        String status) {

    UUID accountId = UUID.randomUUID();

    UserAccount account = new UserAccount(accountId);

    account.setEmail(
            "authorization-test-"
                    + UUID.randomUUID()
                    + "@example.com");

    account.setPasswordHash("test-password-hash");
    account.setRole(role);
    account.setStatus(status);

    userRepository.saveAndFlush(account);

    return accountId;
}

@Test
void allowsActiveAdminToCreateOffer() {

    UUID adminId = createTestAccount(
            "ADMIN", "ACTIVE");

    UUID applicationId =
            createApplication("APPROVED");

    LoanOffer offer = offerService.createDraft(
            adminId,
            applicationId,
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    assertNotNull(offer.getId());
    assertEquals("DRAFT", offer.getStatus());
    assertEquals(1, offer.getVersion());
}

@Test
void rejectsBorrowerCreatingOffer() {

    UUID borrowerId = createTestAccount(
            "BORROWER", "ACTIVE");

    UUID applicationId =
            createApplication("APPROVED");

    assertOfferCreationForbidden(
            borrowerId, applicationId);
}

@Test
void rejectsDisabledAdminCreatingOffer() {

    UUID adminId = createTestAccount(
            "ADMIN", "DISABLED");

    UUID applicationId =
            createApplication("APPROVED");

    assertOfferCreationForbidden(
            adminId, applicationId);
}

@Test
void rejectsDisabledOperationsStaff() {

    UUID operationsId = createTestAccount(
            "OPERATIONS", "DISABLED");

    UUID applicationId =
            createApplication("APPROVED");

    assertOfferCreationForbidden(
            operationsId, applicationId);
}

@Test
void rejectsUnknownStaffAccount() {

    UUID applicationId =
            createApplication("APPROVED");

    assertOfferCreationForbidden(
            UUID.randomUUID(), applicationId);
}

@Test
void rejectsMissingStaffId() {

    UUID applicationId =
            createApplication("APPROVED");

    assertOfferCreationForbidden(
            null, applicationId);
}

private void assertOfferCreationForbidden(
        UUID accountId,
        UUID applicationId) {

    ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> offerService.createDraft(
                    accountId,
                    applicationId,
                    new BigDecimal("100000.00"),
                    new BigDecimal("12.0000"),
                    12
            )
    );

    assertEquals(
            403,
            exception.getStatusCode().value()
    );

    assertTrue(
            offerRepository
                    .findByApplicationIdOrderByVersionDesc(
                            applicationId)
                    .isEmpty()
    );
}

@Test
void recordsAuditWhenOfferIsCreated() {

    UUID applicationId =
            createApplication("APPROVED");

    LoanOffer offer = offerService.createDraft(
            staffId,
            applicationId,
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    entityManager.flush();
    entityManager.clear();

    List<LoanOfferAudit> auditRecords =
            auditRepository
                    .findByOfferIdOrderByPerformedAtDesc(
                            offer.getId());

    assertEquals(1, auditRecords.size());

    LoanOfferAudit audit = auditRecords.get(0);

    assertNotNull(audit.getId());

    assertEquals(
            offer.getId(),
            audit.getOfferId()
    );

    assertEquals(
            staffId,
            audit.getPerformedBy()
    );

    assertEquals(
            "DRAFT_CREATED",
            audit.getAction()
    );

    assertNotNull(audit.getPerformedAt());
}

@Test
void recordsSeparateAuditForEachOfferVersion() {

    UUID applicationId =
            createApplication("APPROVED");

    UUID adminId = createTestAccount(
            "ADMIN", "ACTIVE");

    LoanOffer first = offerService.createDraft(
            staffId,
            applicationId,
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12
    );

    LoanOffer second = offerService.createDraft(
            adminId,
            applicationId,
            new BigDecimal("100000.00"),
            new BigDecimal("11.0000"),
            12
    );

    entityManager.flush();
    entityManager.clear();

    List<LoanOfferAudit> firstAudit =
            auditRepository
                    .findByOfferIdOrderByPerformedAtDesc(
                            first.getId());

    List<LoanOfferAudit> secondAudit =
            auditRepository
                    .findByOfferIdOrderByPerformedAtDesc(
                            second.getId());

    assertEquals(1, first.getVersion());
    assertEquals(2, second.getVersion());

    assertEquals(1, firstAudit.size());
    assertEquals(1, secondAudit.size());

    assertEquals(
            staffId,
            firstAudit.get(0).getPerformedBy()
    );

    assertEquals(
            adminId,
            secondAudit.get(0).getPerformedBy()
    );

    assertEquals(
            "DRAFT_CREATED",
            firstAudit.get(0).getAction()
    );

    assertEquals(
            "DRAFT_CREATED",
            secondAudit.get(0).getAction()
    );

    assertNotEquals(
            firstAudit.get(0).getId(),
            secondAudit.get(0).getId()
    );
}

}
