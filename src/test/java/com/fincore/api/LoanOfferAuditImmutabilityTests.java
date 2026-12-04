
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.service.LoanOfferService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferAuditImmutabilityTests {

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferService offerService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID auditId;
    private UUID offerId;
    private UUID staffId;

    @BeforeEach
    void setUp() {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();

        staffId = UUID.randomUUID();

        // Create borrower account.

        UserAccount borrower = new UserAccount(borrowerId);

        borrower.setEmail(
                "audit-borrower-"
                        + borrowerId + "@example.com");

        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        // Create authorized staff account.

        UserAccount staff = new UserAccount(staffId);

        staff.setEmail(
                "audit-staff-"
                        + staffId + "@example.com");

        staff.setPasswordHash("test-password-hash");
        staff.setRole("OPERATIONS");
        staff.setStatus("ACTIVE");

        userRepository.saveAndFlush(staff);

        // Create approved loan application.

        LoanApplication application =
                new LoanApplication(applicationId);

        application.setBorrowerId(borrowerId);

        application.setRequestedAmount(
                new BigDecimal("100000.00"));

        application.setRequestedTenureMonths(12);

        application.setPurpose(
                "Audit immutability verification");

        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        // Create a valid offer and its audit record.

        LoanOffer offer = offerService.createDraft(
                staffId,
                applicationId,
                new BigDecimal("100000.00"),
                new BigDecimal("12.0000"),
                12
        );

        offerId = offer.getId();

        auditId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM loan_offer_audit
                WHERE offer_id = ?
                """,
                UUID.class,
                offerId
        );

        assertNotNull(auditId);
    }

    @Test
    void auditRecordCanBeInserted() {

        UUID newAuditId = UUID.randomUUID();

        int inserted = jdbcTemplate.update(
                """
                INSERT INTO loan_offer_audit
                    (id, offer_id, performed_by, action)
                VALUES (?, ?, ?, ?)
                """,
                newAuditId,
                offerId,
                staffId,
                "DRAFT_CREATED"
        );

        assertEquals(1, inserted);
    }

    @Test
    void auditRecordCanBeRead() {

        assertOriginalAuditRecordExists();
    }

    @Test
    void auditRecordCannotBeUpdated() {

        assertMutationRejected(
                """
                UPDATE loan_offer_audit
                SET action = action
                WHERE id = ?
                """,
                auditId
        );

        assertOriginalAuditRecordExists();
    }

    @Test
    void auditRecordCannotBeDeleted() {

        assertMutationRejected(
                """
                DELETE FROM loan_offer_audit
                WHERE id = ?
                """,
                auditId
        );

        assertOriginalAuditRecordExists();
    }

    @Test
    void auditTableCannotBeTruncated() {

        assertMutationRejected(
                "TRUNCATE TABLE loan_offer_audit"
        );

        assertOriginalAuditRecordExists();
    }

    private void assertOriginalAuditRecordExists() {

        String action = jdbcTemplate.queryForObject(
                """
                SELECT action
                FROM loan_offer_audit
                WHERE id = ?
                """,
                String.class,
                auditId
        );

        assertEquals("DRAFT_CREATED", action);
    }

    private void assertMutationRejected(
            String sql,
            Object... parameters) {

        jdbcTemplate.execute(
                (ConnectionCallback<Void>) connection -> {

                    Savepoint savepoint =
                            connection.setSavepoint();

                    try (PreparedStatement statement =
                                 connection.prepareStatement(sql)) {

                        for (int i = 0;
                             i < parameters.length;
                             i++) {

                            statement.setObject(
                                    i + 1,
                                    parameters[i]
                            );
                        }

                        SQLException exception =
                                assertThrows(
                                        SQLException.class,
                                        statement::executeUpdate
                                );

                        assertEquals(
                                "55000",
                                exception.getSQLState()
                        );

                        assertTrue(
                                exception.getMessage().contains(
                                        "Loan offer audit records are immutable"
                                )
                        );

                    } finally {

                        connection.rollback(savepoint);

                        connection.releaseSavepoint(
                                savepoint);
                    }

                    return null;
                }
        );
    }
}
