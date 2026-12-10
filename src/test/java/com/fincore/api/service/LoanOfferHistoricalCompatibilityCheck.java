
package com.fincore.api.service;

import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;

import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferHistoricalCompatibilityCheck {

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID offerId;
    private UUID borrowerId;
    private UUID applicationId;
    private UUID staffId;

    // ==========================================
    // HISTORICAL FIXTURE SELECTION
    // ==========================================

    @BeforeEach
    void setUp() {

        // Never run against the main database.

        assertEquals(
                "fincore_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        List<HistoricalOffer> candidates =
                jdbcTemplate.query(
                        """
                        SELECT
                            o.id AS offer_id,
                            o.application_id,
                            a.borrower_id
                        FROM loan_offers o
                        JOIN loan_applications a
                            ON a.id = o.application_id
                        JOIN user_accounts u
                            ON u.id = a.borrower_id
                        WHERE o.status = 'ISSUED'
                          AND o.issued_at IS NOT NULL
                          AND o.expires_at IS NULL
                          AND a.status = 'APPROVED'
                          AND u.status = 'ACTIVE'
                          AND u.role = 'BORROWER'
                          AND o.tenure_months = (
                              SELECT COUNT(*)
                              FROM loan_offer_repayment_schedule s
                              WHERE s.offer_id = o.id
                          )
                          AND NOT EXISTS (
                              SELECT 1
                              FROM loan_offer_audit audit
                              WHERE audit.offer_id = o.id
                                AND audit.action IN (
                                    'ACCEPTED',
                                    'EXPIRED',
                                    'WITHDRAWN'
                                )
                          )
                        ORDER BY o.id
                        LIMIT 1
                        """,
                        (rs, rowNum) ->
                                new HistoricalOffer(
                                        rs.getObject(
                                                "offer_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "application_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "borrower_id",
                                                UUID.class
                                        )
                                )
                );

        assertFalse(
                candidates.isEmpty(),
                "Historical compatibility check requires "
                        + "an eligible historical issued offer"
        );

        HistoricalOffer historical =
                candidates.getFirst();

        offerId = historical.offerId();

        applicationId = historical.applicationId();

        borrowerId = historical.borrowerId();

        staffId = createStaffAccount();

        assertEquals(
                "ISSUED",
                readStatus()
        );

        assertNotNull(
                readContract().get("issued_at")
        );

        assertNull(
                readContract().get("expires_at")
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 1: HISTORICAL OFFER CANNOT EXPIRE
    // ==========================================

    @Test
    void historicalOfferWithoutDeadlineCannotExpire() {

        OfferSnapshot original =
                readSnapshot();

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> offerService.expireOffer(
                                staffId,
                                offerId
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Loan offer has no expiration deadline",
                exception.getReason()
        );

        assertEquals(
                original,
                readSnapshot()
        );

        assertEquals(
                0L,
                auditCount("EXPIRED")
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 2: HISTORICAL OFFER CAN BE ACCEPTED
    // ==========================================

    @Test
    void historicalOfferWithoutDeadlineCanBeAccepted() {

        OfferSnapshot original =
                readSnapshot();

        LoanOffer accepted =
                offerService.acceptOffer(
                        borrowerId,
                        offerId
                );

        assertEquals(
                offerId,
                accepted.getId()
        );

        assertEquals(
                "ACCEPTED",
                accepted.getStatus()
        );

        assertNull(
                accepted.getExpiresAt()
        );

        assertSuccessfulTransition(
                original,
                "ACCEPTED",
                borrowerId
        );

        assertEquals(
                1L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 3: HISTORICAL OFFER CAN BE WITHDRAWN
    // ==========================================

    @Test
    void historicalOfferWithoutDeadlineCanBeWithdrawn() {

        OfferSnapshot original =
                readSnapshot();

        LoanOffer withdrawn =
                offerService.withdrawOffer(
                        staffId,
                        offerId
                );

        assertEquals(
                offerId,
                withdrawn.getId()
        );

        assertEquals(
                "WITHDRAWN",
                withdrawn.getStatus()
        );

        assertNull(
                withdrawn.getExpiresAt()
        );

        assertSuccessfulTransition(
                original,
                "WITHDRAWN",
                staffId
        );

        assertEquals(
                0L,
                activeOfferCount()
        );
    }

    // ==========================================
    // TEST 4: HISTORICAL DEADLINE IMMUTABILITY
    // ==========================================

    @Test
    void historicalDeadlineCannotBeInvented() {

        OfferSnapshot original =
                readSnapshot();

        SQLException exception =
                executeRejectedUpdate(
                        """
                        UPDATE loan_offers
                        SET expires_at =
                            issued_at + INTERVAL '168 hours'
                        WHERE id = ?
                        """
                );

        assertEquals(
                "23514",
                exception.getSQLState()
        );

        assertTrue(
                exception.getMessage().contains(
                        "Loan offer validity timestamps cannot be modified"
                ),
                exception.getMessage()
        );

        assertEquals(
                original,
                readSnapshot()
        );

        assertNull(
                readContract().get("expires_at")
        );
    }

    // ==========================================
    // TEST 5: HISTORICAL ISSUANCE IMMUTABILITY
    // ==========================================

    @Test
    void historicalIssuanceTimestampCannotBeChanged() {

        OfferSnapshot original =
                readSnapshot();

        SQLException exception =
                executeRejectedUpdate(
                        """
                        UPDATE loan_offers
                        SET issued_at =
                            issued_at + INTERVAL '1 hour'
                        WHERE id = ?
                        """
                );

        assertEquals(
                "23514",
                exception.getSQLState()
        );

        assertTrue(
                exception.getMessage().contains(
                        "Loan offer validity timestamps cannot be modified"
                ),
                exception.getMessage()
        );

        assertEquals(
                original,
                readSnapshot()
        );
    }

    // ==========================================
    // SUCCESSFUL TRANSITION VERIFICATION
    // ==========================================

    private void assertSuccessfulTransition(
            OfferSnapshot original,
            String expectedStatus,
            UUID expectedActor) {

        OfferSnapshot current =
                readSnapshot();

        assertEquals(
                expectedStatus,
                current.status()
        );

        assertEquals(
                original.contract(),
                current.contract()
        );

        assertEquals(
                original.schedule(),
                current.schedule()
        );

        assertEquals(
                original.applicationStatus(),
                current.applicationStatus()
        );

        assertEquals(
                original.audits().size() + 1,
                current.audits().size()
        );

        assertTrue(
                current.audits()
                        .containsAll(original.audits())
        );

        assertEquals(
                1L,
                auditCount(expectedStatus)
        );

        assertEquals(
                expectedActor,
                auditActor(expectedStatus)
        );

        assertEquals(
                0L,
                auditCount("EXPIRED")
        );

        assertNull(
                current.contract().get("expires_at")
        );
    }

    // ==========================================
    // SAVEPOINT-BASED SQL REJECTION
    // ==========================================

    private SQLException executeRejectedUpdate(
            String sql) {

        return jdbcTemplate.execute(
                (ConnectionCallback<SQLException>)
                        connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try {

                        try (PreparedStatement statement =
                                     connection.prepareStatement(sql)) {

                            statement.setObject(
                                    1,
                                    offerId
                            );

                            return assertThrows(
                                    SQLException.class,
                                    statement::executeUpdate
                            );
                        }

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint
                        );
                    }
                }
        );
    }

    // ==========================================
    // HISTORICAL OFFER RECORD
    // ==========================================

    private record HistoricalOffer(
            UUID offerId,
            UUID applicationId,
            UUID borrowerId) {
    }

    // ==========================================
    // COMPLETE DATABASE SNAPSHOT
    // ==========================================

    private record OfferSnapshot(
            String status,
            Map<String, Object> contract,
            List<Map<String, Object>> schedule,
            List<Map<String, Object>> audits,
            String applicationStatus) {
    }

    private OfferSnapshot readSnapshot() {

        return new OfferSnapshot(
                readStatus(),
                readContract(),
                readSchedule(),
                readAudits(),
                readApplicationStatus()
        );
    }

    private String readStatus() {

        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_offers
                WHERE id = ?
                """,
                String.class,
                offerId
        );
    }

    private Map<String, Object> readContract() {

        return jdbcTemplate.queryForMap(
                """
                SELECT
                    id,
                    application_id,
                    version,
                    principal_amount,
                    annual_interest_rate,
                    tenure_months,
                    total_interest,
                    total_repayment,
                    created_at,
                    issued_at,
                    expires_at
                FROM loan_offers
                WHERE id = ?
                """,
                offerId
        );
    }

    private List<Map<String, Object>> readSchedule() {

        return jdbcTemplate.queryForList(
                """
                SELECT *
                FROM loan_offer_repayment_schedule
                WHERE offer_id = ?
                ORDER BY installment_number
                """,
                offerId
        );
    }

    private List<Map<String, Object>> readAudits() {

        return jdbcTemplate.queryForList(
                """
                SELECT *
                FROM loan_offer_audit
                WHERE offer_id = ?
                ORDER BY performed_at, id
                """,
                offerId
        );
    }

    private String readApplicationStatus() {

        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM loan_applications
                WHERE id = ?
                """,
                String.class,
                applicationId
        );
    }

    // ==========================================
    // AUDIT VERIFICATION
    // ==========================================

    private long auditCount(String action) {

        Long count =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offer_audit
                        WHERE offer_id = ?
                          AND action = ?
                        """,
                        Long.class,
                        offerId,
                        action
                );

        assertNotNull(count);

        return count;
    }

    private UUID auditActor(String action) {

        return jdbcTemplate.queryForObject(
                """
                SELECT performed_by
                FROM loan_offer_audit
                WHERE offer_id = ?
                  AND action = ?
                """,
                UUID.class,
                offerId,
                action
        );
    }

    // ==========================================
    // ACTIVE OFFER VERIFICATION
    // ==========================================

    private long activeOfferCount() {

        Long count =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offers
                        WHERE application_id = ?
                          AND status IN (
                              'ISSUED',
                              'ACCEPTED'
                          )
                        """,
                        Long.class,
                        applicationId
                );

        assertNotNull(count);

        return count;
    }

    // ==========================================
    // TEMPORARY STAFF ACCOUNT
    // ==========================================

    private UUID createStaffAccount() {

        UUID id = UUID.randomUUID();

        UserAccount staff =
                new UserAccount(id);

        staff.setEmail(
                "historical-compatibility-"
                        + id
                        + "@example.com"
        );

        staff.setPasswordHash(
                "test-password-hash"
        );

        staff.setRole("OPERATIONS");

        staff.setStatus("ACTIVE");

        userRepository.saveAndFlush(staff);

        return id;
    }


// ==========================================
// TEST 6: V23 HISTORICAL DEADLINE PROTECTION
// ==========================================

@Test
void databaseRejectsHistoricalExpirationWithoutDeadline() {

    OfferSnapshot original = readSnapshot();

    assertEquals("ISSUED", original.status());

    assertNull(
            original.contract().get("expires_at")
    );

    assertHistoricalExpirationRejected();

    assertEquals(
            original,
            readSnapshot()
    );

    assertEquals(
            0L,
            auditCount("EXPIRED")
    );

    assertEquals(
            1L,
            activeOfferCount()
    );
}


// ==========================================
// TEST 7: REPEATED HISTORICAL EXPIRATION
//         MUST REMAIN REJECTED
// ==========================================

@Test
void repeatedHistoricalExpirationRemainsRejected() {

    OfferSnapshot original = readSnapshot();

    assertHistoricalExpirationRejected();

    assertHistoricalExpirationRejected();

    assertEquals(
            original,
            readSnapshot()
    );

    assertNull(
            readContract().get("expires_at")
    );

    assertEquals(
            "ISSUED",
            readStatus()
    );

    assertEquals(
            0L,
            auditCount("EXPIRED")
    );

    assertEquals(
            1L,
            activeOfferCount()
    );
}


// ==========================================
// TEST 8: HISTORICAL EXPIRATION CANNOT
//         INVENT A DEADLINE
// ==========================================

@Test
void historicalOfferCannotExpireByInventingDeadline() {

    OfferSnapshot original = readSnapshot();

    SQLException exception =
            executeRejectedUpdate(
                    """
                    UPDATE loan_offers
                    SET status = 'EXPIRED',
                        expires_at =
                            issued_at + INTERVAL '1 second'
                    WHERE id = ?
                    """
            );

    assertEquals(
            "23514",
            exception.getSQLState()
    );

    assertTrue(
            exception.getMessage().contains(
                    "Loan offer validity timestamps cannot be modified"
            ),
            exception.getMessage()
    );

    assertEquals(
            original,
            readSnapshot()
    );

    assertNull(
            readContract().get("expires_at")
    );

    assertEquals(
            "ISSUED",
            readStatus()
    );

    assertEquals(
            0L,
            auditCount("EXPIRED")
    );

    assertEquals(
            1L,
            activeOfferCount()
    );
}


// ==========================================
// HISTORICAL EXPIRATION REJECTION HELPER
// ==========================================

private void assertHistoricalExpirationRejected() {

    OfferSnapshot original = readSnapshot();

    assertEquals(
            "ISSUED",
            original.status()
    );

    assertNull(
            original.contract().get("expires_at")
    );

    SQLException exception =
            executeRejectedUpdate(
                    """
                    UPDATE loan_offers
                    SET status = 'EXPIRED'
                    WHERE id = ?
                    """
            );

    assertEquals(
            "23514",
            exception.getSQLState(),
            exception.getMessage()
    );

    assertTrue(
            exception.getMessage().contains(
                    "Loan offer has no expiration deadline"
            ),
            exception.getMessage()
    );

    org.postgresql.util.PSQLException pgException =
            assertInstanceOf(
                    org.postgresql.util.PSQLException.class,
                    exception
            );

    assertNotNull(
            pgException.getServerErrorMessage()
    );

    assertEquals(
            "chk_loan_offer_expiration_deadline_required",
            pgException.getServerErrorMessage()
                    .getConstraint()
    );

    assertEquals(
            original,
            readSnapshot()
    );

    assertEquals(
            0L,
            auditCount("EXPIRED")
    );

    assertEquals(
            1L,
            activeOfferCount()
    );
}

}
