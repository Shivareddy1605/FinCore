
package com.fincore.api.service;

import com.fincore.api.dto.LoanCalculationResult;
import com.fincore.api.dto.LoanOfferResponse;
import com.fincore.api.dto.LoanOfferScheduleResponse;
import com.fincore.api.dto.RepaymentInstallment;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferQueryServiceTests {

    @Autowired
    private LoanOfferQueryService queryService;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanCalculationService calculationService;

    @Autowired
    private LoanOfferScheduleBackfillService backfillService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID borrowerId;
    private UUID otherBorrowerId;
    private UUID adminId;
    private UUID operationsId;
    private UUID applicationId;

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

        borrowerId = createUser("BORROWER", "ACTIVE");

        otherBorrowerId =
                createUser("BORROWER", "ACTIVE");

        adminId = createUser("ADMIN", "ACTIVE");

        operationsId =
                createUser("OPERATIONS", "ACTIVE");

        applicationId = createApplication(borrowerId);
    }

    // ==========================================
    // TEST 1: ADMIN CAN VIEW ALL OFFER VERSIONS
    // ==========================================

    @Test
    void adminCanViewAllOfferVersions() {

        LoanOffer first = createDraft();

        LoanOffer second = createDraft();

        offerService.issueOffer(
                operationsId,
                first.getId()
        );

        List<LoanOfferResponse> offers =
                queryService.findAllForStaff(
                        adminId,
                        applicationId
                );

        assertEquals(2, offers.size());

        assertEquals(
                second.getId(),
                offers.get(0).id()
        );

        assertEquals(
                "DRAFT",
                offers.get(0).status()
        );

        assertEquals(
                first.getId(),
                offers.get(1).id()
        );

        assertEquals(
                "ISSUED",
                offers.get(1).status()
        );

        assertEquals(2, offers.get(0).version());

        assertEquals(1, offers.get(1).version());
    }

    // ==========================================
    // TEST 2: OPERATIONS ACCESS
    // ==========================================

    @Test
    void operationsCanViewAllOfferVersions() {

        createDraft();

        createDraft();

        List<LoanOfferResponse> offers =
                queryService.findAllForStaff(
                        operationsId,
                        applicationId
                );

        assertEquals(2, offers.size());
    }

    // ==========================================
    // TEST 3: BORROWER CANNOT USE STAFF QUERY
    // ==========================================

    @Test
    void borrowerCannotUseStaffQuery() {

        createDraft();

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findAllForStaff(
                        borrowerId,
                        applicationId
                )
        );
    }

    // ==========================================
    // TEST 4: DISABLED STAFF
    // ==========================================

    @Test
    void disabledStaffCannotRetrieveOffers() {

        UUID disabledStaff =
                createUser("OPERATIONS", "DISABLED");

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findAllForStaff(
                        disabledStaff,
                        applicationId
                )
        );
    }

    // ==========================================
    // TEST 5: UNKNOWN APPLICATION
    // ==========================================

    @Test
    void staffQueryRejectsUnknownApplication() {

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findAllForStaff(
                        adminId,
                        UUID.randomUUID()
                )
        );
    }

    // ==========================================
    // TEST 6: BORROWER CANNOT SEE INTERNAL DRAFTS
    // ==========================================

    @Test
    void borrowerCanOnlySeeVisibleOffers() {

        LoanOffer issued = createIssuedOffer();

        createDraft();

        List<LoanOfferResponse> offers =
                queryService.findMine(
                        borrowerId,
                        applicationId
                );

        assertEquals(1, offers.size());

        assertEquals(
                issued.getId(),
                offers.getFirst().id()
        );

        assertEquals(
                "ISSUED",
                offers.getFirst().status()
        );
    }

    // ==========================================
    // TEST 7: ACCEPTED OFFER REMAINS VISIBLE
    // ==========================================

    @Test
    void borrowerCanViewAcceptedOffer() {

        LoanOffer issued = createIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                issued.getId()
        );

        List<LoanOfferResponse> offers =
                queryService.findMine(
                        borrowerId,
                        applicationId
                );

        assertEquals(1, offers.size());

        assertEquals(
                "ACCEPTED",
                offers.getFirst().status()
        );

        LoanOfferResponse response =
                queryService.findMineById(
                        borrowerId,
                        issued.getId()
                );

        assertEquals(
                "ACCEPTED",
                response.status()
        );

        assertOfferFinancialTerms(response);
    }

    // ==========================================
    // TEST 8: APPLICATION OWNERSHIP
    // ==========================================

    @Test
    void borrowerCannotListAnotherBorrowersOffers() {

        createIssuedOffer();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMine(
                        otherBorrowerId,
                        applicationId
                )
        );
    }

    // ==========================================
    // TEST 9: EMPTY VISIBLE OFFER LIST
    // ==========================================

    @Test
    void draftOnlyApplicationReturnsEmptyList() {

        createDraft();

        createDraft();

        List<LoanOfferResponse> offers =
                queryService.findMine(
                        borrowerId,
                        applicationId
                );

        assertTrue(offers.isEmpty());
    }

    // ==========================================
    // TEST 10: INDIVIDUAL OFFER RETRIEVAL
    // ==========================================

    @Test
    void ownerCanRetrieveIssuedOfferDetails() {

        LoanOffer issued = createIssuedOffer();

        LoanOfferResponse response =
                queryService.findMineById(
                        borrowerId,
                        issued.getId()
                );

        assertEquals(
                issued.getId(),
                response.id()
        );

        assertEquals(
                applicationId,
                response.applicationId()
        );

        assertEquals(1, response.version());

        assertEquals("ISSUED", response.status());

        assertNotNull(response.createdAt());

        assertOfferFinancialTerms(response);
    }

    // ==========================================
    // TEST 11: CROSS-BORROWER OFFER RETRIEVAL
    // ==========================================

    @Test
    void borrowerCannotRetrieveAnotherBorrowersOffer() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMineById(
                        otherBorrowerId,
                        issued.getId()
                )
        );
    }

    // ==========================================
    // TEST 12: DIRECT DRAFT RETRIEVAL
    // ==========================================

    @Test
    void borrowerCannotRetrieveDraftById() {

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMineById(
                        borrowerId,
                        draft.getId()
                )
        );
    }

    // ==========================================
    // TESTS 13-14: TERMINAL OFFER VISIBILITY
    // V23-COMPATIBLE FIXTURE
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "EXPIRED",
            "WITHDRAWN"
    })
    void terminalOffersAreHiddenFromBorrower(
            String status) {

        UUID offerId;

        LoanOffer terminalOffer;

        if ("EXPIRED".equals(status)) {

            offerId = createOverdueIssuedOffer();

            terminalOffer =
                    offerService.expireOffer(
                            operationsId,
                            offerId
                    );

        } else {

            offerId = createIssuedOffer().getId();

            terminalOffer =
                    offerService.withdrawOffer(
                            operationsId,
                            offerId
                    );
        }

        assertEquals(
                offerId,
                terminalOffer.getId()
        );

        assertEquals(
                status,
                terminalOffer.getStatus()
        );

        long originalAuditCount =
                countAudits(offerId);

        assertEquals(3L, originalAuditCount);

        assertTrue(
                queryService.findMine(
                        borrowerId,
                        applicationId
                ).isEmpty()
        );

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMineById(
                        borrowerId,
                        offerId
                )
        );

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMySchedule(
                        borrowerId,
                        offerId
                )
        );

        List<LoanOfferResponse> staffOffers =
                queryService.findAllForStaff(
                        adminId,
                        applicationId
                );

        assertEquals(1, staffOffers.size());

        assertEquals(
                offerId,
                staffOffers.getFirst().id()
        );

        assertEquals(
                status,
                staffOffers.getFirst().status()
        );

        assertOfferFinancialTerms(
                staffOffers.getFirst()
        );

        assertEquals(
                originalAuditCount,
                countAudits(offerId)
        );
    }

    // ==========================================
    // TEST 15: DISABLED BORROWER
    // ==========================================

    @Test
    void disabledBorrowerCannotRetrieveOffers() {

        LoanOffer issued = createIssuedOffer();

        UserAccount borrower =
                userRepository.findById(borrowerId)
                        .orElseThrow();

        borrower.setStatus("DISABLED");

        userRepository.saveAndFlush(borrower);

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMine(
                        borrowerId,
                        applicationId
                )
        );

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMineById(
                        borrowerId,
                        issued.getId()
                )
        );

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMySchedule(
                        borrowerId,
                        issued.getId()
                )
        );
    }

    // ==========================================
    // TESTS 16-17: STAFF CANNOT USE BORROWER QUERY
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "ADMIN",
            "OPERATIONS"
    })
    void staffCannotUseBorrowerQuery(String role) {

        LoanOffer issued = createIssuedOffer();

        UUID staffId = "ADMIN".equals(role)
                ? adminId
                : operationsId;

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMine(
                        staffId,
                        applicationId
                )
        );

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMineById(
                        staffId,
                        issued.getId()
                )
        );

        assertRejected(
                HttpStatus.FORBIDDEN,
                () -> queryService.findMySchedule(
                        staffId,
                        issued.getId()
                )
        );
    }

    // ==========================================
    // TEST 18: UNKNOWN OFFER
    // ==========================================

    @Test
    void unknownOfferIsRejected() {

        UUID unknownOfferId = UUID.randomUUID();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMineById(
                        borrowerId,
                        unknownOfferId
                )
        );

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMySchedule(
                        borrowerId,
                        unknownOfferId
                )
        );
    }

    // ==========================================
    // TEST 19: COMPLETE REPAYMENT SCHEDULE
    // ==========================================

    @Test
    void ownerCanRetrieveCompleteRepaymentSchedule() {

        LoanOffer issued = createIssuedOffer();

        LoanOfferScheduleResponse response =
                queryService.findMySchedule(
                        borrowerId,
                        issued.getId()
                );

        assertEquals(
                issued.getId(),
                response.offerId()
        );

        assertEquals(TENURE, response.tenureMonths());

        assertMoneyEquals(
                PRINCIPAL,
                response.principalAmount()
        );

        assertMoneyEquals(
                TOTAL_INTEREST,
                response.totalInterest()
        );

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                response.totalRepayment()
        );

        assertScheduleIntegrity(
                response.installments()
        );
    }

    // ==========================================
    // TEST 20: ACCEPTED OFFER SCHEDULE
    // ==========================================

    @Test
    void acceptedOfferScheduleRemainsAccessible() {

        LoanOffer issued = createIssuedOffer();

        offerService.acceptOffer(
                borrowerId,
                issued.getId()
        );

        LoanOfferScheduleResponse response =
                queryService.findMySchedule(
                        borrowerId,
                        issued.getId()
                );

        assertScheduleIntegrity(
                response.installments()
        );
    }

    // ==========================================
    // TEST 21: UNAUTHORIZED SCHEDULE ACCESS
    // ==========================================

    @Test
    void borrowerCannotRetrieveAnotherBorrowersSchedule() {

        LoanOffer issued = createIssuedOffer();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMySchedule(
                        otherBorrowerId,
                        issued.getId()
                )
        );
    }

    // ==========================================
    // TEST 22: INTERNAL DRAFT SCHEDULE ACCESS
    // ==========================================

    @Test
    void draftScheduleIsHiddenFromBorrower() {

        LoanOffer draft = createDraft();

        assertRejected(
                HttpStatus.NOT_FOUND,
                () -> queryService.findMySchedule(
                        borrowerId,
                        draft.getId()
                )
        );
    }

    // ==========================================
    // TEST 23: READ OPERATIONS DO NOT CREATE AUDITS
    // ==========================================

    @Test
    void retrievalDoesNotModifyOfferOrAuditHistory() {

        LoanOffer issued = createIssuedOffer();

        UUID offerId = issued.getId();

        long originalAuditCount =
                countAudits(offerId);

        assertEquals(2L, originalAuditCount);

        queryService.findAllForStaff(
                adminId,
                applicationId
        );

        queryService.findMine(
                borrowerId,
                applicationId
        );

        queryService.findMineById(
                borrowerId,
                offerId
        );

        queryService.findMySchedule(
                borrowerId,
                offerId
        );

        assertEquals(
                originalAuditCount,
                countAudits(offerId)
        );

        assertEquals(
                "ISSUED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        String.class,
                        offerId
                )
        );

        System.out.println();

        System.out.println(
                "=== SECURE OFFER RETRIEVAL VERIFIED ==="
        );

        System.out.println(
                "Offer status preserved: ISSUED"
        );

        System.out.println(
                "Original audit records: "
                        + originalAuditCount
        );

        System.out.println(
                "New audit records from retrieval: 0"
        );

        System.out.println(
                "======================================="
        );
    }

    // ==========================================
    // OVERDUE OFFER FIXTURE
    // ==========================================

    private UUID createOverdueIssuedOffer() {

        UUID offerId = UUID.randomUUID();

        LoanCalculationResult calculation =
                calculationService.calculate(
                        PRINCIPAL,
                        ANNUAL_RATE,
                        TENURE
                );

        OffsetDateTime now = databaseTime();

        OffsetDateTime createdAt =
                now.minusDays(10);

        OffsetDateTime issuedAt =
                now.minusDays(9);

        OffsetDateTime expiresAt =
                issuedAt.plusDays(7);

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO loan_offers (
                            id,
                            application_id,
                            version,
                            principal_amount,
                            annual_interest_rate,
                            tenure_months,
                            total_interest,
                            total_repayment,
                            status,
                            created_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            'DRAFT',
                            ?
                        )
                        """,
                        offerId,
                        applicationId,
                        1,
                        calculation.principalAmount(),
                        calculation.annualInterestRate(),
                        calculation.tenureMonths(),
                        calculation.totalInterest(),
                        calculation.totalRepayment(),
                        createdAt
                )
        );

        assertEquals(
                TENURE,
                backfillService.backfillOffer(offerId)
        );

        insertAudit(
                offerId,
                adminId,
                "DRAFT_CREATED",
                createdAt
        );

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE loan_offers
                        SET status = 'ISSUED',
                            issued_at = ?,
                            expires_at = ?
                        WHERE id = ?
                          AND status = 'DRAFT'
                        """,
                        issuedAt,
                        expiresAt,
                        offerId
                )
        );

        insertAudit(
                offerId,
                operationsId,
                "ISSUED",
                issuedAt
        );

        OffsetDateTime persistedDeadline =
                jdbcTemplate.queryForObject(
                        """
                        SELECT expires_at
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        (rs, rowNum) ->
                                rs.getObject(
                                        "expires_at",
                                        OffsetDateTime.class
                                ),
                        offerId
                );

        assertNotNull(persistedDeadline);

        assertFalse(
                databaseTime().isBefore(
                        persistedDeadline
                ),
                "Expiration fixture must be overdue"
        );

        assertEquals(
                "ISSUED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM loan_offers
                        WHERE id = ?
                        """,
                        String.class,
                        offerId
                )
        );

        assertEquals(
                2L,
                countAudits(offerId)
        );

        return offerId;
    }

    private void insertAudit(
            UUID offerId,
            UUID actorId,
            String action,
            OffsetDateTime performedAt) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO loan_offer_audit (
                            id,
                            offer_id,
                            performed_by,
                            action,
                            performed_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        UUID.randomUUID(),
                        offerId,
                        actorId,
                        action,
                        performedAt
                )
        );
    }

    private OffsetDateTime databaseTime() {

        return jdbcTemplate.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) ->
                        rs.getObject(
                                1,
                                OffsetDateTime.class
                        )
        );
    }

    // ==========================================
    // FIXTURE HELPERS
    // ==========================================

    private UUID createUser(
            String role,
            String status) {

        UUID id = UUID.randomUUID();

        UserAccount user = new UserAccount(id);

        user.setEmail(
                "offer-query-"
                        + id
                        + "@example.com"
        );

        user.setPasswordHash("test-password-hash");

        user.setRole(role);

        user.setStatus(status);

        userRepository.saveAndFlush(user);

        return id;
    }

    private UUID createApplication(UUID ownerId) {

        UUID id = UUID.randomUUID();

        LoanApplication application =
                new LoanApplication(id);

        application.setBorrowerId(ownerId);

        application.setRequestedAmount(PRINCIPAL);

        application.setRequestedTenureMonths(TENURE);

        application.setPurpose(
                "Secure loan offer retrieval verification"
        );

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        return id;
    }

    private LoanOffer createDraft() {

        return offerService.createDraft(
                adminId,
                applicationId,
                PRINCIPAL,
                ANNUAL_RATE,
                TENURE
        );
    }

    private LoanOffer createIssuedOffer() {

        LoanOffer draft = createDraft();

        return offerService.issueOffer(
                operationsId,
                draft.getId()
        );
    }

    // ==========================================
    // ASSERTION HELPERS
    // ==========================================

    private void assertRejected(
            HttpStatus expectedStatus,
            Runnable operation) {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        operation::run
                );

        assertEquals(
                expectedStatus,
                exception.getStatusCode()
        );
    }

    private void assertOfferFinancialTerms(
            LoanOfferResponse response) {

        assertMoneyEquals(
                PRINCIPAL,
                response.principalAmount()
        );

        assertMoneyEquals(
                ANNUAL_RATE,
                response.annualInterestRate()
        );

        assertEquals(
                TENURE,
                response.tenureMonths()
        );

        assertMoneyEquals(
                TOTAL_INTEREST,
                response.totalInterest()
        );

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                response.totalRepayment()
        );
    }

    private void assertScheduleIntegrity(
            List<RepaymentInstallment> installments) {

        assertEquals(TENURE, installments.size());

        BigDecimal totalPrincipal = BigDecimal.ZERO;

        BigDecimal totalInterest = BigDecimal.ZERO;

        BigDecimal totalRepayment = BigDecimal.ZERO;

        BigDecimal expectedOpening = PRINCIPAL;

        for (int i = 0; i < installments.size(); i++) {

            RepaymentInstallment installment =
                    installments.get(i);

            assertEquals(
                    i + 1,
                    installment.installmentNumber()
            );

            assertMoneyEquals(
                    expectedOpening,
                    installment.openingBalance()
            );

            assertMoneyEquals(
                    installment.principalAmount()
                            .add(installment.interestAmount()),
                    installment.installmentAmount()
            );

            assertMoneyEquals(
                    installment.openingBalance()
                            .subtract(
                                    installment.principalAmount()
                            ),
                    installment.closingBalance()
            );

            totalPrincipal = totalPrincipal.add(
                    installment.principalAmount()
            );

            totalInterest = totalInterest.add(
                    installment.interestAmount()
            );

            totalRepayment = totalRepayment.add(
                    installment.installmentAmount()
            );

            expectedOpening =
                    installment.closingBalance();
        }

        assertMoneyEquals(
                PRINCIPAL,
                totalPrincipal
        );

        assertMoneyEquals(
                TOTAL_INTEREST,
                totalInterest
        );

        assertMoneyEquals(
                TOTAL_REPAYMENT,
                totalRepayment
        );

        assertMoneyEquals(
                BigDecimal.ZERO,
                expectedOpening
        );
    }

    private long countAudits(UUID offerId) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loan_offer_audit
                WHERE offer_id = ?
                """,
                Long.class,
                offerId
        );

        assertNotNull(count);

        return count;
    }

    private void assertMoneyEquals(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + " but found " + actual
        );
    }
}
