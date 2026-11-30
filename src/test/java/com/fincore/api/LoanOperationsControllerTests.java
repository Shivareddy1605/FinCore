
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.service.JwtService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanOperationsControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private LoanApplicationRepository loanRepository;

    @Autowired
    private JwtService jwtService;

    private UserAccount createUser(
            String role,
            String status) {

        UserAccount user = new UserAccount(UUID.randomUUID());

        user.setEmail(
                "operations-test-" + UUID.randomUUID()
                        + "@example.com");

        user.setPasswordHash("test-password-hash");
        user.setRole(role);
        user.setStatus(status);

        return userAccountRepository.saveAndFlush(user);
    }

    private String tokenFor(UserAccount user) {
        return jwtService.generateToken(user);
    }

    private UUID createApplication(
            UUID borrowerId,
            String status) {

        LoanApplication application =
                new LoanApplication(UUID.randomUUID());

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(
                new BigDecimal("50000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Education");
        application.setStatus(status);

        return loanRepository.saveAndFlush(application).getId();
    }

    @Test
    void unauthenticatedRequestsAreRejected()
            throws Exception {

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void borrowerCannotAccessOperationsQueue()
            throws Exception {

        UserAccount borrower =
                createUser("BORROWER", "ACTIVE");

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted")
                .header("Authorization",
                        "Bearer " + tokenFor(borrower)))
                .andExpect(status().isForbidden());
    }

    @Test
    void activeOperationsAndAdminCanAccessQueue()
            throws Exception {

        UserAccount operations =
                createUser("OPERATIONS", "ACTIVE");

        UserAccount admin =
                createUser("ADMIN", "ACTIVE");

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted")
                .header("Authorization",
                        "Bearer " + tokenFor(operations)))
                .andExpect(status().isOk());

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted")
                .header("Authorization",
                        "Bearer " + tokenFor(admin)))
                .andExpect(status().isOk());
    }

    @Test
    void disabledStaffCannotAccessQueue()
            throws Exception {

        UserAccount staff =
                createUser("OPERATIONS", "DISABLED");

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted")
                .header("Authorization",
                        "Bearer " + tokenFor(staff)))
                .andExpect(status().isForbidden());
    }

    @Test
    void queueContainsOnlySubmittedApplications()
            throws Exception {

        UserAccount staff =
                createUser("OPERATIONS", "ACTIVE");

        UserAccount borrower =
                createUser("BORROWER", "ACTIVE");

        UUID submittedId = createApplication(
                borrower.getId(), "SUBMITTED");

        createApplication(borrower.getId(), "DRAFT");
        createApplication(borrower.getId(), "CANCELLED");

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted")
                .header("Authorization",
                        "Bearer " + tokenFor(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(submittedId.toString()))
                .andExpect(jsonPath("$.content[0].status")
                        .value("SUBMITTED"));
    }

    @Test
    void invalidPaginationParametersAreRejected()
            throws Exception {

        UserAccount staff =
                createUser("OPERATIONS", "ACTIVE");

        String token = tokenFor(staff);

        String[] invalidQueries = {
                "?page=-1&size=20",
                "?page=0&size=0",
                "?page=0&size=101"
        };

        for (String query : invalidQueries) {

            mockMvc.perform(get(
                    "/api/operations/loan-applications/submitted"
                            + query)
                    .header("Authorization",
                            "Bearer " + token))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void queueSupportsPagination()
            throws Exception {

        UserAccount staff =
                createUser("OPERATIONS", "ACTIVE");

        UserAccount borrower =
                createUser("BORROWER", "ACTIVE");

        for (int i = 0; i < 5; i++) {
            createApplication(borrower.getId(), "SUBMITTED");
        }

        String token = tokenFor(staff);

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted"
                        + "?page=0&size=2")
                .header("Authorization",
                        "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.content.length()").value(2));

        mockMvc.perform(get(
                "/api/operations/loan-applications/submitted"
                        + "?page=2&size=2")
                .header("Authorization",
                        "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

@Test
void operationsStaffCanStartReview() throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(borrower.getId(), "SUBMITTED");

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + tokenFor(staff)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));

    org.junit.jupiter.api.Assertions.assertEquals(
            "UNDER_REVIEW",
            loanRepository.findById(id).orElseThrow().getStatus()
    );
}

@Test
void adminCanStartReview() throws Exception {

    UserAccount admin = createUser("ADMIN", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(borrower.getId(), "SUBMITTED");

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + tokenFor(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
}

@Test
void borrowerCannotStartReview() throws Exception {

    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(borrower.getId(), "SUBMITTED");

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + tokenFor(borrower)))
            .andExpect(status().isForbidden());

    org.junit.jupiter.api.Assertions.assertEquals(
            "SUBMITTED",
            loanRepository.findById(id).orElseThrow().getStatus()
    );
}

@Test
void disabledStaffCannotStartReview() throws Exception {

    UserAccount staff = createUser("OPERATIONS", "DISABLED");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(borrower.getId(), "SUBMITTED");

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + tokenFor(staff)))
            .andExpect(status().isForbidden());

    org.junit.jupiter.api.Assertions.assertEquals(
            "SUBMITTED",
            loanRepository.findById(id).orElseThrow().getStatus()
    );
}

@Test
void repeatedReviewRequestReturnsConflict() throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(borrower.getId(), "SUBMITTED");

    String token = tokenFor(staff);

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk());

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review", id)
            .header("Authorization", "Bearer " + token))
            .andExpect(status().isConflict());

    org.junit.jupiter.api.Assertions.assertEquals(
            "UNDER_REVIEW",
            loanRepository.findById(id).orElseThrow().getStatus()
    );
}


@Test
void draftAndCancelledApplicationsCannotEnterReview()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    String token = tokenFor(staff);

    for (String state : new String[]{"DRAFT", "CANCELLED"}) {

        UUID id = createApplication(borrower.getId(), state);

        mockMvc.perform(post(
                "/api/operations/loan-applications/{id}/start-review", id)
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());

        org.junit.jupiter.api.Assertions.assertEquals(
                state,
                loanRepository.findById(id).orElseThrow().getStatus()
        );
    }
}

@Test
void nonexistentApplicationCannotEnterReview()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review",
            UUID.randomUUID())
            .header("Authorization", "Bearer " + tokenFor(staff)))
            .andExpect(status().isNotFound());
}

@Test
void unauthenticatedUserCannotStartReview()
        throws Exception {

    mockMvc.perform(post(
            "/api/operations/loan-applications/{id}/start-review",
            UUID.randomUUID()))
            .andExpect(status().isUnauthorized());
}


}
