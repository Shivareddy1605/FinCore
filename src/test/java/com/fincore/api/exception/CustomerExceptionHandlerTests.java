
package com.fincore.api.exception;

import org.junit.jupiter.api.Test;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerExceptionHandlerTests {

    private final CustomerExceptionHandler handler =
            new CustomerExceptionHandler();

    private static final String DEADLINE_CONSTRAINT =
            "chk_loan_offer_acceptance_deadline";

    private static final String DEADLINE_ERROR =
            "Loan offer acceptance deadline has expired";

    // ==========================================
    // TEST 1: DEADLINE VIOLATION RETURNS HTTP 409
    // ==========================================

    @Test
    void deadlineViolationReturnsConflict() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23514",
                        DEADLINE_CONSTRAINT
                );

        ResponseEntity<String> response =
                handler.handleDataIntegrityViolation(
                        exception
                );

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        assertEquals(
                DEADLINE_ERROR,
                response.getBody()
        );
    }

    // ==========================================
    // TEST 2: NESTED DEADLINE EXCEPTION
    // ==========================================

    @Test
    void nestedDeadlineViolationReturnsConflict() {

        PSQLException pgException =
                createPostgresException(
                        "23514",
                        DEADLINE_CONSTRAINT
                );

        RuntimeException intermediate =
                new RuntimeException(
                        "Persistence operation failed",
                        pgException
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Database update failed",
                        intermediate
                );

        ResponseEntity<String> response =
                handler.handleDataIntegrityViolation(
                        exception
                );

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        assertEquals(
                DEADLINE_ERROR,
                response.getBody()
        );
    }

    // ==========================================
    // TEST 3: EXISTING CUSTOMER EMAIL PROTECTION
    // ==========================================

    @Test
    void duplicateCustomerEmailReturnsConflict() {

        SQLException sqlException =
                new SQLException(
                        "duplicate key violates unique constraint "
                                + "uk_customers_email",
                        "23505"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Customer insertion failed",
                        sqlException
                );

        ResponseEntity<String> response =
                handler.handleDataIntegrityViolation(
                        exception
                );

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        assertEquals(
                "Email already registered",
                response.getBody()
        );
    }

    // ==========================================
    // TEST 4: OTHER CHECK CONSTRAINT VIOLATIONS
    // ==========================================

    @Test
    void unrelatedCheckViolationIsNotTranslated() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23514",
                        "chk_loan_offer_expiration_chronology"
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 5: WRONG SQLSTATE
    // ==========================================

    @Test
    void deadlineConstraintWithWrongSqlStateIsRejected() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23505",
                        DEADLINE_CONSTRAINT
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 6: ACTIVE OFFER UNIQUE INDEX
    // ==========================================

    @Test
    void activeOfferUniquenessViolationIsNotTranslated() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23505",
                        "uq_loan_offers_single_active_offer"
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 7: MISSING CONSTRAINT METADATA
    // ==========================================

    @Test
    void missingConstraintNameIsNotTranslated() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23514",
                        null
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 8: MISSING SERVER ERROR METADATA
    // ==========================================

    @Test
    void missingServerErrorMessageIsNotTranslated() {

        PSQLException pgException =
                mock(PSQLException.class);

        when(pgException.getSQLState())
                .thenReturn("23514");

        when(pgException.getServerErrorMessage())
                .thenReturn(null);

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Database update failed",
                        pgException
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 9: MESSAGE ALONE IS INSUFFICIENT
    // ==========================================

    @Test
    void deadlineMessageWithoutMetadataIsNotTranslated() {

        SQLException sqlException =
                new SQLException(
                        DEADLINE_ERROR
                                + " "
                                + DEADLINE_CONSTRAINT,
                        "23514"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Database update failed",
                        sqlException
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 10: MISSING ROOT CAUSE
    // ==========================================

    @Test
    void exceptionWithoutCauseIsRethrown() {

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Unknown database failure"
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 11: SIMILAR CONSTRAINT NAME
    // ==========================================

    @Test
    void similarConstraintNameIsNotTranslated() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23514",
                        DEADLINE_CONSTRAINT + "_other"
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 12: FOREIGN KEY VIOLATION
    // ==========================================

    @Test
    void foreignKeyViolationIsNotTranslated() {

        DataIntegrityViolationException exception =
                createPostgresViolation(
                        "23503",
                        "fk_loan_offer_application"
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 13: CUSTOMER EMAIL WITH WRONG SQLSTATE
    // ==========================================

    @Test
    void customerEmailWithWrongSqlStateIsNotTranslated() {

        SQLException sqlException =
                new SQLException(
                        "Constraint violation uk_customers_email",
                        "23514"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Database update failed",
                        sqlException
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // TEST 14: NULL SQL ERROR MESSAGE
    // ==========================================

    @Test
    void nullSqlErrorMessageIsNotTranslated() {

        SQLException sqlException =
                new SQLException(
                        (String) null,
                        "23505"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Database update failed",
                        sqlException
                );

        assertOriginalExceptionRethrown(exception);
    }

    // ==========================================
    // POSTGRESQL EXCEPTION FIXTURES
    // ==========================================

    private PSQLException createPostgresException(
            String sqlState,
            String constraintName) {

        ServerErrorMessage serverError =
                mock(ServerErrorMessage.class);

        when(serverError.getConstraint())
                .thenReturn(constraintName);

        PSQLException pgException =
                mock(PSQLException.class);

        when(pgException.getSQLState())
                .thenReturn(sqlState);

        when(pgException.getServerErrorMessage())
                .thenReturn(serverError);

        return pgException;
    }

    private DataIntegrityViolationException
            createPostgresViolation(
                    String sqlState,
                    String constraintName) {

        return new DataIntegrityViolationException(
                "Database integrity violation",
                createPostgresException(
                        sqlState,
                        constraintName
                )
        );
    }

    // ==========================================
    // ORIGINAL EXCEPTION PRESERVATION
    // ==========================================

    private void assertOriginalExceptionRethrown(
            DataIntegrityViolationException original) {

        DataIntegrityViolationException actual =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> handler
                                .handleDataIntegrityViolation(
                                        original
                                )
                );

        assertSame(original, actual);
    }


// ==========================================
// V23 EXPIRATION EXCEPTION PROTECTION
// ==========================================

private static final String EXPIRATION_CONSTRAINT =
        "chk_loan_offer_expiration_deadline";

private static final String EXPIRATION_REQUIRED_CONSTRAINT =
        "chk_loan_offer_expiration_deadline_required";

private static final String EXPIRATION_ERROR =
        "Loan offer expiration deadline has not been reached";

private static final String EXPIRATION_REQUIRED_ERROR =
        "Loan offer has no expiration deadline";


// ==========================================
// TEST 15: PREMATURE EXPIRATION RETURNS 409
// ==========================================

@Test
void prematureExpirationReturnsConflict() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23514",
                    EXPIRATION_CONSTRAINT
            );

    assertExpirationConflict(
            exception,
            EXPIRATION_ERROR
    );
}


// ==========================================
// TEST 16: MISSING DEADLINE RETURNS 409
// ==========================================

@Test
void missingExpirationDeadlineReturnsConflict() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23514",
                    EXPIRATION_REQUIRED_CONSTRAINT
            );

    assertExpirationConflict(
            exception,
            EXPIRATION_REQUIRED_ERROR
    );
}


// ==========================================
// TEST 17: NESTED EXPIRATION EXCEPTION
// ==========================================

@Test
void nestedPrematureExpirationReturnsConflict() {

    PSQLException pgException =
            createPostgresException(
                    "23514",
                    EXPIRATION_CONSTRAINT
            );

    RuntimeException intermediate =
            new RuntimeException(
                    "Persistence operation failed",
                    pgException
            );

    DataIntegrityViolationException exception =
            new DataIntegrityViolationException(
                    "Database update failed",
                    intermediate
            );

    assertExpirationConflict(
            exception,
            EXPIRATION_ERROR
    );
}


// ==========================================
// TEST 18: NESTED MISSING DEADLINE EXCEPTION
// ==========================================

@Test
void nestedMissingExpirationDeadlineReturnsConflict() {

    PSQLException pgException =
            createPostgresException(
                    "23514",
                    EXPIRATION_REQUIRED_CONSTRAINT
            );

    RuntimeException intermediate =
            new RuntimeException(
                    "Persistence operation failed",
                    pgException
            );

    DataIntegrityViolationException exception =
            new DataIntegrityViolationException(
                    "Database update failed",
                    intermediate
            );

    assertExpirationConflict(
            exception,
            EXPIRATION_REQUIRED_ERROR
    );
}


// ==========================================
// TEST 19: EXPIRATION WITH WRONG SQLSTATE
// ==========================================

@Test
void expirationConstraintWithWrongSqlStateIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23505",
                    EXPIRATION_CONSTRAINT
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 20: MISSING DEADLINE WRONG SQLSTATE
// ==========================================

@Test
void requiredExpirationConstraintWithWrongSqlStateIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23505",
                    EXPIRATION_REQUIRED_CONSTRAINT
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 21: SIMILAR EXPIRATION CONSTRAINT
// ==========================================

@Test
void similarExpirationConstraintIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23514",
                    EXPIRATION_CONSTRAINT + "_other"
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 22: SIMILAR REQUIRED CONSTRAINT
// ==========================================

@Test
void similarRequiredExpirationConstraintIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    "23514",
                    EXPIRATION_REQUIRED_CONSTRAINT + "_other"
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 23: EXPIRATION MESSAGE ALONE
//          MUST NOT BE TRANSLATED
// ==========================================

@Test
void expirationMessageWithoutMetadataIsNotTranslated() {

    SQLException sqlException =
            new SQLException(
                    EXPIRATION_ERROR
                            + " "
                            + EXPIRATION_CONSTRAINT,
                    "23514"
            );

    DataIntegrityViolationException exception =
            new DataIntegrityViolationException(
                    "Database update failed",
                    sqlException
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 24: MISSING DEADLINE MESSAGE ALONE
// ==========================================

@Test
void requiredExpirationMessageWithoutMetadataIsNotTranslated() {

    SQLException sqlException =
            new SQLException(
                    EXPIRATION_REQUIRED_ERROR
                            + " "
                            + EXPIRATION_REQUIRED_CONSTRAINT,
                    "23514"
            );

    DataIntegrityViolationException exception =
            new DataIntegrityViolationException(
                    "Database update failed",
                    sqlException
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 25: NULL SQLSTATE
// ==========================================

@Test
void expirationConstraintWithNullSqlStateIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    null,
                    EXPIRATION_CONSTRAINT
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// TEST 26: REQUIRED DEADLINE NULL SQLSTATE
// ==========================================

@Test
void requiredExpirationConstraintWithNullSqlStateIsNotTranslated() {

    DataIntegrityViolationException exception =
            createPostgresViolation(
                    null,
                    EXPIRATION_REQUIRED_CONSTRAINT
            );

    assertOriginalExceptionRethrown(exception);
}


// ==========================================
// EXPIRATION CONFLICT ASSERTION HELPER
// ==========================================

private void assertExpirationConflict(
        DataIntegrityViolationException exception,
        String expectedMessage) {

    ResponseEntity<String> response =
            handler.handleDataIntegrityViolation(
                    exception
            );

    assertEquals(
            HttpStatus.CONFLICT,
            response.getStatusCode()
    );

    assertEquals(
            expectedMessage,
            response.getBody()
    );
}

}
