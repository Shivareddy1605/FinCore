
package com.fincore.api.service;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferIssuanceEligibilityTests {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;

    private UUID staffId;

    private static final BigDecimal PRINCIPAL =
            new BigDecimal("100000.00");

    private static final BigDecimal ANNUAL_RATE =
            new BigDecimal("12.0000");

    private static final BigDecimal TOTAL_INTEREST =
            new BigDecimal("6618.53");

    private static final BigDecimal TOTAL_REPAYMENT =
            new BigDecimal("106618.53");

    private static final int TENURE = 12;

    @BeforeEach
    void setUp() {

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        borrowerId = createUser("BORROWER");

        staffId = createUser("OPERATIONS");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "REJECTED"
    })
    void shouldRejectIssuanceForUnapprovedApplication(
            String applicationStatus) {

        UUID applicationId = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Application eligibility verification"
        );

        application.setStatus(applicationStatus);

        applicationRepository.saveAndFlush(application);

        // Create a synthetic historical draft directly.
        //
        // This intentionally bypasses draft creation
        // eligibility checks so issuance can be
        // independently tested.

        UUID offerId = UUID.randomUUID();

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE,
                TOTAL_INTEREST,
                TOTAL_REPAYMENT,
                "DRAFT"
        );

        offerRepository.saveAndFlush(offer);

        // Ensure schedule completeness cannot be
        // the reason for issuance rejection.

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.issueOffer(
                                staffId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Only approved applications can have issued offers",
                exception.getReason()
        );

        // Verify that the offer remains unchanged.

        String persistedOfferStatus =
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        String.class,
                        offerId
                );

        assertEquals("DRAFT", persistedOfferStatus);

        // Verify the application remains unchanged.

        String persistedApplicationStatus =
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_applications
                        WHERE id = ?
                        """,
                        String.class,
                        applicationId
                );

        assertEquals(
                applicationStatus,
                persistedApplicationStatus
        );

        // Verify that no issuance audit was created.

        Long issuedAuditCount =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND action = 'ISSUED'
                        """,
                        Long.class,
                        offerId
                );

        assertNotNull(issuedAuditCount);

        assertEquals(
                0L,
                issuedAuditCount.longValue()
        );

        // Verify that the original schedule remains intact.

        Long installmentCount =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_repayment_schedule
                        WHERE offer_id = ?
                        """,
                        Long.class,
                        offerId
                );

        assertNotNull(installmentCount);

        assertEquals(
                (long) TENURE,
                installmentCount.longValue()
        );

        System.out.println();

        System.out.println(
                "=== APPLICATION ELIGIBILITY VERIFIED ==="
        );

        System.out.println(
                "Application status: "
                        + persistedApplicationStatus
        );

        System.out.println(
                "Issuance rejected: HTTP 409"
        );

        System.out.println(
                "Offer status: "
                        + persistedOfferStatus
        );

        System.out.println(
                "ISSUED audit events: "
                        + issuedAuditCount
        );

        System.out.println(
                "Repayment installments preserved: "
                        + installmentCount
        );

        System.out.println(
                "========================================"
        );
    }

    private UUID createUser(String role) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "issuance-eligibility-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus("ACTIVE");

        userRepository.saveAndFlush(user);

        return id;
    }
}
