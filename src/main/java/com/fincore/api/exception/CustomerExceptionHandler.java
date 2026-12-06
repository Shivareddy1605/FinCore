
package com.fincore.api.exception;

import java.sql.SQLException;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CustomerExceptionHandler {

    private static final String UNIQUE_VIOLATION =
            "23505";

    private static final String CHECK_VIOLATION =
            "23514";

    private static final String CUSTOMER_EMAIL_CONSTRAINT =
            "uk_customers_email";

    private static final String ACCEPTANCE_DEADLINE_CONSTRAINT =
            "chk_loan_offer_acceptance_deadline";

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<String> handleDataIntegrityViolation(
            DataIntegrityViolationException exception) {

        Throwable cause = exception;

        while (cause != null) {

            // ==========================================
            // LOAN OFFER ACCEPTANCE DEADLINE
            // ==========================================

            if (cause instanceof PSQLException pgException
                    && CHECK_VIOLATION.equals(
                            pgException.getSQLState())) {

                ServerErrorMessage serverError =
                        pgException.getServerErrorMessage();

                if (serverError != null
                        && ACCEPTANCE_DEADLINE_CONSTRAINT.equals(
                                serverError.getConstraint())) {

                    return ResponseEntity
                            .status(HttpStatus.CONFLICT)
                            .body(
                                    "Loan offer acceptance deadline has expired"
                            );
                }
            }

            // ==========================================
            // DUPLICATE CUSTOMER EMAIL
            // ==========================================

            if (cause instanceof SQLException sqlException
                    && UNIQUE_VIOLATION.equals(
                            sqlException.getSQLState())
                    && sqlException.getMessage() != null
                    && sqlException.getMessage().contains(
                            CUSTOMER_EMAIL_CONSTRAINT)) {

                return ResponseEntity
                        .status(HttpStatus.CONFLICT)
                        .body("Email already registered");
            }

            cause = cause.getCause();
        }

        // ==========================================
        // UNRECOGNIZED INTEGRITY VIOLATIONS
        // ==========================================

        // Preserve existing exception behaviour.
        // Do not incorrectly classify unrelated
        // database failures as deadline violations.

        throw exception;
    }
}
