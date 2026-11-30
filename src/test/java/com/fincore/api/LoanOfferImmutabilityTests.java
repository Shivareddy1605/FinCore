
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanOffer;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.LoanOfferRepository;
import com.fincore.api.repository.UserAccountRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoanOfferImmutabilityTests {

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private LoanApplicationRepository applicationRepository;

    @Autowired
    private LoanOfferRepository offerRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void issuedOfferFinancialTermsCannotBeChanged() {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();

        UserAccount borrower = new UserAccount(borrowerId);
        borrower.setEmail(
                "offer-test-" + UUID.randomUUID() + "@example.com");
        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application = new LoanApplication(applicationId);
        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(new BigDecimal("100000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Immutability verification");
        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                new BigDecimal("100000.00"),
                new BigDecimal("12.0000"),
                12,
                new BigDecimal("12000.00"),
                new BigDecimal("112000.00"),
                "ISSUED"
        );

        offerRepository.saveAndFlush(offer);

        assertTriggerRejects(
                "UPDATE loan_offers " +
                "SET principal_amount = 90000.00 WHERE id = ?",
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertTriggerRejects(
                "UPDATE loan_offers " +
                "SET annual_interest_rate = 15.0000 WHERE id = ?",
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        assertTriggerRejects(
                "UPDATE loan_offers " +
                "SET tenure_months = 24 WHERE id = ?",
                offerId,
                "Issued loan offer terms cannot be modified"
        );

        BigDecimal principal = jdbcTemplate.queryForObject(
                "SELECT principal_amount FROM loan_offers WHERE id = ?",
                BigDecimal.class,
                offerId
        );

        BigDecimal rate = jdbcTemplate.queryForObject(
                "SELECT annual_interest_rate FROM loan_offers WHERE id = ?",
                BigDecimal.class,
                offerId
        );

        Integer tenure = jdbcTemplate.queryForObject(
                "SELECT tenure_months FROM loan_offers WHERE id = ?",
                Integer.class,
                offerId
        );

        assertNotNull(principal);
        assertNotNull(rate);
        assertNotNull(tenure);

        assertEquals(
                0,
                new BigDecimal("100000.00").compareTo(principal)
        );

        assertEquals(
                0,
                new BigDecimal("12.0000").compareTo(rate)
        );

        assertEquals(12, tenure.intValue());
    }

    @Test
    void issuedOfferCannotBeDeleted() {

        UUID borrowerId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();

        UserAccount borrower = new UserAccount(borrowerId);
        borrower.setEmail(
                "offer-delete-test-" + UUID.randomUUID()
                        + "@example.com");
        borrower.setPasswordHash("test-password-hash");
        borrower.setRole("BORROWER");
        borrower.setStatus("ACTIVE");

        userRepository.saveAndFlush(borrower);

        LoanApplication application = new LoanApplication(applicationId);
        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(new BigDecimal("100000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Deletion protection test");
        application.setStatus("APPROVED");

        applicationRepository.saveAndFlush(application);

        LoanOffer offer = new LoanOffer(
                offerId,
                applicationId,
                1,
                new BigDecimal("100000.00"),
                new BigDecimal("12.0000"),
                12,
                new BigDecimal("12000.00"),
                new BigDecimal("112000.00"),
                "ISSUED"
        );

        offerRepository.saveAndFlush(offer);

        assertTriggerRejects(
                "DELETE FROM loan_offers WHERE id = ?",
                offerId,
                "Issued loan offers cannot be deleted"
        );

        Long remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM loan_offers WHERE id = ?",
                Long.class,
                offerId
        );

        assertNotNull(remaining);
        assertEquals(1L, remaining.longValue());
    }

@Test
void invalidOfferStatusTransitionsAreRejected() {

    UUID borrowerId = UUID.randomUUID();
    UUID applicationId = UUID.randomUUID();
    UUID offerId = UUID.randomUUID();

    UserAccount borrower = new UserAccount(borrowerId);
    borrower.setEmail(
            "offer-status-" + UUID.randomUUID() + "@example.com");
    borrower.setPasswordHash("test-password-hash");
    borrower.setRole("BORROWER");
    borrower.setStatus("ACTIVE");

    userRepository.saveAndFlush(borrower);

    LoanApplication application =
            new LoanApplication(applicationId);

    application.setBorrowerId(borrowerId);
    application.setRequestedAmount(new BigDecimal("100000.00"));
    application.setRequestedTenureMonths(12);
    application.setPurpose("Status transition test");
    application.setStatus("APPROVED");

    applicationRepository.saveAndFlush(application);

    LoanOffer offer = new LoanOffer(
            offerId,
            applicationId,
            1,
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12,
            new BigDecimal("12000.00"),
            new BigDecimal("112000.00"),
            "ISSUED"
    );

    offerRepository.saveAndFlush(offer);

    assertTriggerRejects(
            "UPDATE loan_offers SET status = 'DRAFT' WHERE id = ?",
            offerId,
            "Invalid loan offer status transition"
    );

    assertTriggerRejects(
            "UPDATE loan_offers SET status = 'APPROVED' WHERE id = ?",
            offerId,
            "Invalid loan offer status transition"
    );

    String finalStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_offers WHERE id = ?",
            String.class,
            offerId
    );

    assertEquals("ISSUED", finalStatus);
}

@Test
void draftOfferTermsCannotChangeDuringIssuance() {

    UUID borrowerId = UUID.randomUUID();
    UUID applicationId = UUID.randomUUID();
    UUID offerId = UUID.randomUUID();

    UserAccount borrower = new UserAccount(borrowerId);
    borrower.setEmail(
            "offer-issuance-" + UUID.randomUUID()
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
    application.setPurpose("Issuance protection test");
    application.setStatus("APPROVED");

    applicationRepository.saveAndFlush(application);

    LoanOffer offer = new LoanOffer(
            offerId,
            applicationId,
            1,
            new BigDecimal("100000.00"),
            new BigDecimal("12.0000"),
            12,
            new BigDecimal("12000.00"),
            new BigDecimal("112000.00"),
            "DRAFT"
    );

    offerRepository.saveAndFlush(offer);

    // Changing principal and issuing simultaneously
    // must be rejected by PostgreSQL.
    assertTriggerRejects(
            """
            UPDATE loan_offers
            SET status = 'ISSUED',
                principal_amount = 90000.00
            WHERE id = ?
            """,
            offerId,
            "Issued loan offer terms cannot be modified"
    );

    String status = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_offers WHERE id = ?",
            String.class,
            offerId
    );

    BigDecimal principal = jdbcTemplate.queryForObject(
            "SELECT principal_amount FROM loan_offers WHERE id = ?",
            BigDecimal.class,
            offerId
    );

    assertEquals("DRAFT", status);

    assertNotNull(principal);
    assertEquals(
            0,
            new BigDecimal("100000.00")
                    .compareTo(principal)
    );

    // Issuance without modifying terms is permitted
    // by the current database trigger.
    int updated = jdbcTemplate.update(
            """
            UPDATE loan_offers
            SET status = 'ISSUED'
            WHERE id = ?
            """,
            offerId
    );

    assertEquals(1, updated);

    String issuedStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_offers WHERE id = ?",
            String.class,
            offerId
    );

    assertEquals("ISSUED", issuedStatus);
}


    private void assertTriggerRejects(
            String sql,
            UUID offerId,
            String expectedMessage) {

        jdbcTemplate.execute((Connection connection) -> {

            Savepoint savepoint = connection.setSavepoint();

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setObject(1, offerId);

                SQLException exception = assertThrows(
                        SQLException.class,
                        statement::executeUpdate
                );

                assertTrue(
                        exception.getMessage().contains(expectedMessage),
                        "Expected database trigger error: " + expectedMessage
                );

            } finally {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            }

            return null;
        });
    }
}
