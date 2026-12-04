
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOfferAudit;
import com.fincore.api.entity.LoanOfferRepaymentSchedule;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.LoanOfferAuditRepository;
import com.fincore.api.repository.LoanOfferRepaymentScheduleRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@SpringBootTest
class LoanOfferRepaymentRollbackTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private LoanOfferRepaymentScheduleRepository
            scheduleRepository;

    @MockitoSpyBean
    private LoanOfferAuditRepository auditRepository;

    private UUID staffId;
    private UUID borrowerId;
    private UUID applicationId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final int TENURE = 12;

    @BeforeEach
    void setUp() {

        staffId = UUID.randomUUID();
        borrowerId = UUID.randomUUID();
        applicationId = UUID.randomUUID();

        // Create authorized staff account.

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "rollback-staff-"
                        + staffId
                        + "@example.com");

        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        userRepository.saveAndFlush(staff);

        // Create borrower account.

        UserAccount borrower =
                new UserAccount(borrowerId);

        borrower.setEmail(
                "rollback-borrower-"
                        + borrowerId
                        + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        // Create approved loan application.

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Repayment transaction rollback test");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);
    }

    @Test
    void scheduleFailureRollsBackLoanOffer() {

        AtomicReference<UUID> attemptedOfferId =
                new AtomicReference<>();

        // Simulate failure during schedule persistence.

        doAnswer(invocation -> {

            List<LoanOfferRepaymentSchedule> schedule =
                    invocation.getArgument(0);

            assertEquals(TENURE, schedule.size());

            UUID offerId = schedule.get(0).getOfferId();

            attemptedOfferId.set(offerId);

            // Confirm that the offer has already been
            // written inside the active transaction.

            assertEquals(
                    1L,
                    countRecords(
                            """
                            SELECT COUNT(*)
                            FROM loan_offers
                            WHERE id = ?
                            """,
                            offerId
                    )
            );

            throw new DataIntegrityViolationException(
                    "Simulated repayment schedule insertion failure");

        }).when(scheduleRepository)
                .saveAllAndFlush(anyList());

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        this::createOffer
                );

        assertTrue(
                exception.getMessage().contains(
                        "Simulated repayment schedule insertion failure"));

        verify(scheduleRepository, times(1))
                .saveAllAndFlush(anyList());

        // Audit persistence must never be reached.

        verify(auditRepository, never())
                .saveAndFlush(any(LoanOfferAudit.class));

        assertNotNull(attemptedOfferId.get());

        // Verify actual committed database state.

        assertTransactionRolledBack(
                attemptedOfferId.get());
    }

    @Test
    void auditFailureRollsBackOfferAndSchedule() {

        AtomicReference<UUID> attemptedOfferId =
                new AtomicReference<>();

        // Simulate failure after schedule persistence.

        doAnswer(invocation -> {

            LoanOfferAudit audit =
                    invocation.getArgument(0);

            UUID offerId = audit.getOfferId();

            attemptedOfferId.set(offerId);

            // Confirm the offer has already been written.

            assertEquals(
                    1L,
                    countRecords(
                            """
                            SELECT COUNT(*)
                            FROM loan_offers
                            WHERE id = ?
                            """,
                            offerId
                    )
            );

            // Confirm all repayment installments have
            // already been written in the transaction.

            assertEquals(
                    (long) TENURE,
                    countRecords(
                            """
                            SELECT COUNT(*)
                            FROM loan_offer_repayment_schedule
                            WHERE offer_id = ?
                            """,
                            offerId
                    )
            );

            throw new DataIntegrityViolationException(
                    "Simulated audit insertion failure");

        }).when(auditRepository)
                .saveAndFlush(any(LoanOfferAudit.class));

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        this::createOffer
                );

        assertTrue(
                exception.getMessage().contains(
                        "Simulated audit insertion failure"));

        verify(scheduleRepository, times(1))
                .saveAllAndFlush(anyList());

        verify(auditRepository, times(1))
                .saveAndFlush(any(LoanOfferAudit.class));

        assertNotNull(attemptedOfferId.get());

        // Verify that every financial write
        // has been rolled back.

        assertTransactionRolledBack(
                attemptedOfferId.get());
    }

    private void createOffer() {

        offerService.createDraft(
                staffId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private void assertTransactionRolledBack(
            UUID offerId) {

        // No committed loan offer.

        assertEquals(
                0L,
                countRecords(
                        """
                        SELECT COUNT(*)
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        offerId
                )
        );

        // No committed repayment installments.

        assertEquals(
                0L,
                countRecords(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        offerId
                )
        );

        // No committed offer audit records.

        assertEquals(
                0L,
                countRecords(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                        """,
                        offerId
                )
        );

        // No other offers created for the application.

        assertTrue(
                offerRepository
                        .findByApplicationIdOrderByVersionDesc(
                                applicationId)
                        .isEmpty());

        // Original application must remain unchanged.

        LoanApplication application =
                applicationRepository
                        .findById(applicationId)
                        .orElseThrow();

        assertEquals(
                "APPROVED",
                application.getStatus());
    }

    private long countRecords(
            String sql,
            UUID id) {

        Long count = jdbcTemplate.queryForObject(
                sql,
                Long.class,
                id
        );

        assertNotNull(count);

        return count;
    }

    @AfterEach
    void cleanUp() {

        // Only remove setup records when no committed
        // loan offers exist.
        //
        // Never attempt to delete immutable audit records.

        if (applicationId != null
                && offerRepository
                        .findByApplicationIdOrderByVersionDesc(
                                applicationId)
                        .isEmpty()) {

            applicationRepository.deleteById(
                    applicationId);

            userRepository.deleteById(borrowerId);

            userRepository.deleteById(staffId);
        }
    }
}
