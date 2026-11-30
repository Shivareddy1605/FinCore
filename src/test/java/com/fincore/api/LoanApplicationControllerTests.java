
package com.fincore.api;

import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.UserAccountRepository;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.fincore.api.repository.LoanApplicationRepository;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanApplicationControllerTests {

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private UserAccountRepository userAccountRepository;

        @Autowired
        private LoanApplicationRepository loanApplicationRepository;

        private static final String PASSWORD = "FinCore@Test2026!";

        private String newEmail() {
                return "loan-api-" + UUID.randomUUID() + "@example.com";
        }

        private String credentials(String email) {
                return """
                                {
                                    "email": "%s",
                                    "password": "%s"
                                }
                                """.formatted(email, PASSWORD);
        }

        private String applicationBody() {
                return """
                                {
                                    "requestedAmount": 125000.75,
                                    "requestedTenureMonths": 24,
                                    "purpose": "Education"
                                }
                                """;
        }

        private String registerAndLogin(String email) throws Exception {

                mockMvc.perform(post("/api/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(credentials(email)))
                                .andExpect(status().isCreated());

                String response = mockMvc.perform(post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(credentials(email)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                return JsonPath.read(response, "$.accessToken");
        }

        private String createApplication(String token) throws Exception {

                String response = mockMvc.perform(post("/api/loan-applications")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applicationBody()))
                                .andExpect(status().isCreated())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                return JsonPath.read(response, "$.id");
        }

        @Test
        void unauthenticatedRequestsAreRejected() throws Exception {

                mockMvc.perform(post("/api/loan-applications")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applicationBody()))
                                .andExpect(status().isUnauthorized());

                mockMvc.perform(get("/api/loan-applications"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void authenticatedBorrowerCanCreateDraftApplication()
                        throws Exception {

                String token = registerAndLogin(newEmail());

                mockMvc.perform(post("/api/loan-applications")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applicationBody()))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.id").exists())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(125000.75))
                                .andExpect(jsonPath("$.requestedTenureMonths")
                                                .value(24))
                                .andExpect(jsonPath("$.purpose")
                                                .value("Education"))
                                .andExpect(jsonPath("$.status")
                                                .value("DRAFT"))
                                .andExpect(jsonPath("$.createdAt").exists())
                                .andExpect(jsonPath("$.updatedAt").exists());
        }

        @Test
        void invalidLoanApplicationsAreRejected() throws Exception {

                String token = registerAndLogin(newEmail());

                String[] invalidRequests = {
                                """
                                                {
                                                    "requestedAmount": 0,
                                                    "requestedTenureMonths": 24,
                                                    "purpose": "Education"
                                                }
                                                """,
                                """
                                                {
                                                    "requestedAmount": 10000,
                                                    "requestedTenureMonths": 121,
                                                    "purpose": "Education"
                                                }
                                                """,
                                """
                                                {
                                                    "requestedAmount": 10000,
                                                    "requestedTenureMonths": 12,
                                                    "purpose": "   "
                                                }
                                                """,
                                """
                                                {
                                                    "requestedAmount": 10000.123,
                                                    "requestedTenureMonths": 12,
                                                    "purpose": "Education"
                                                }
                                                """
                };

                for (String body : invalidRequests) {

                        mockMvc.perform(post("/api/loan-applications")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                        .andExpect(status().isBadRequest());
                }
        }

        @Test
        void borrowerCanListAndRetrieveOwnApplications()
                        throws Exception {

                String token = registerAndLogin(newEmail());

                String applicationId = createApplication(token);

                mockMvc.perform(get("/api/loan-applications")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id")
                                                .value(applicationId));

                mockMvc.perform(get("/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id")
                                                .value(applicationId))
                                .andExpect(jsonPath("$.status")
                                                .value("DRAFT"));
        }

        @Test
        void borrowerCannotAccessAnotherBorrowersApplication()
                        throws Exception {

                String borrowerAToken = registerAndLogin(newEmail());
                String borrowerBToken = registerAndLogin(newEmail());

                String applicationId = createApplication(borrowerAToken);

                mockMvc.perform(get("/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + borrowerBToken))
                                .andExpect(status().isNotFound());

                mockMvc.perform(get("/api/loan-applications")
                                .header("Authorization", "Bearer " + borrowerBToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$").isEmpty());
        }

        @Test
        void disabledBorrowerCannotCreateLoanApplication()
                        throws Exception {

                String email = newEmail();
                String token = registerAndLogin(email);

                UserAccount account = userAccountRepository
                                .findByEmail(email)
                                .orElseThrow();

                account.setStatus("DISABLED");
                userAccountRepository.saveAndFlush(account);

                mockMvc.perform(post("/api/loan-applications")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applicationBody()))
                                .andExpect(status().isForbidden());
        }

        @Test
        void nonBorrowerRoleCannotCreateLoanApplication()
                        throws Exception {

                String email = newEmail();
                String token = registerAndLogin(email);

                UserAccount account = userAccountRepository
                                .findByEmail(email)
                                .orElseThrow();

                account.setRole("OPERATIONS");
                userAccountRepository.saveAndFlush(account);

                mockMvc.perform(post("/api/loan-applications")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applicationBody()))
                                .andExpect(status().isForbidden());
        }

        @Test
        void borrowerCanSubmitOwnDraftApplication()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(applicationId))
                                .andExpect(jsonPath("$.status").value("SUBMITTED"));

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("SUBMITTED"));
        }

        @Test
        void borrowerCannotSubmitSameApplicationTwice()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk());

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isConflict());
        }

        @Test
        void borrowerCannotSubmitAnotherBorrowersApplication()
                        throws Exception {

                String borrowerAToken = registerAndLogin(newEmail());
                String borrowerBToken = registerAndLogin(newEmail());

                String applicationId = createApplication(borrowerAToken);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + borrowerBToken))
                                .andExpect(status().isNotFound());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + borrowerAToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("DRAFT"));
        }

        @Test
        void unauthenticatedBorrowerCannotSubmitApplication()
                        throws Exception {

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                UUID.randomUUID()))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void submittingApplicationUpdatesAuditTimestamp()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String beforeResponse = mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("DRAFT"))
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String originalTimestamp = JsonPath.read(beforeResponse, "$.updatedAt");

                String submitResponse = mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String updatedTimestamp = JsonPath.read(submitResponse, "$.updatedAt");

                java.time.OffsetDateTime before = java.time.OffsetDateTime.parse(originalTimestamp);

                java.time.OffsetDateTime after = java.time.OffsetDateTime.parse(updatedTimestamp);

                assertTrue(
                                after.isAfter(before),
                                "Submission must advance the updated_at timestamp");
        }

        @Test
        void borrowerCanUpdateOnlyRequestedAmount()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String updateBody = """
                                {
                                    "requestedAmount": 75000.50
                                }
                                """;

                mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(75000.50))
                                .andExpect(jsonPath("$.requestedTenureMonths")
                                                .value(24))
                                .andExpect(jsonPath("$.purpose")
                                                .value("Education"))
                                .andExpect(jsonPath("$.status")
                                                .value("DRAFT"));

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(75000.50));
        }

        @Test
        void borrowerCanUpdateTenureAndPurpose()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String updateBody = """
                                {
                                    "requestedTenureMonths": 36,
                                    "purpose": "  Home renovation  "
                                }
                                """;

                mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(125000.75))
                                .andExpect(jsonPath("$.requestedTenureMonths")
                                                .value(36))
                                .andExpect(jsonPath("$.purpose")
                                                .value("Home renovation"))
                                .andExpect(jsonPath("$.status")
                                                .value("DRAFT"));
        }

        @Test
        void emptyOrInvalidDraftUpdatesAreRejected()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String[] invalidBodies = {
                                "{}",
                                """
                                                {
                                                    "requestedAmount": 0
                                                }
                                                """,
                                """
                                                {
                                                    "requestedAmount": 100.123
                                                }
                                                """,
                                """
                                                {
                                                    "requestedTenureMonths": 121
                                                }
                                                """,
                                """
                                                {
                                                    "purpose": "   "
                                                }
                                                """
                };

                for (String body : invalidBodies) {

                        mockMvc.perform(patch(
                                        "/api/loan-applications/{id}",
                                        applicationId)
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                        .andExpect(status().isBadRequest());
                }

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(125000.75))
                                .andExpect(jsonPath("$.status")
                                                .value("DRAFT"));
        }

        @Test
        void submittedApplicationCannotBeEdited()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk());

                mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "requestedAmount": 99999.00
                                                }
                                                """))
                                .andExpect(status().isConflict());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(125000.75))
                                .andExpect(jsonPath("$.status")
                                                .value("SUBMITTED"));
        }

        @Test
        void borrowerCannotEditAnotherBorrowersApplication()
                        throws Exception {

                String tokenA = registerAndLogin(newEmail());
                String tokenB = registerAndLogin(newEmail());

                String applicationId = createApplication(tokenA);

                mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + tokenB)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "purpose": "Unauthorized change"
                                                }
                                                """))
                                .andExpect(status().isNotFound());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + tokenA))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.purpose")
                                                .value("Education"));
        }

        @Test
        void updatingDraftAdvancesAuditTimestamp()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String beforeResponse = mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String originalTimestamp = JsonPath.read(beforeResponse, "$.updatedAt");

                String afterResponse = mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "purpose": "Medical expenses"
                                                }
                                                """))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String updatedTimestamp = JsonPath.read(afterResponse, "$.updatedAt");

                assertTrue(
                                java.time.OffsetDateTime.parse(updatedTimestamp)
                                                .isAfter(
                                                                java.time.OffsetDateTime.parse(
                                                                                originalTimestamp)),
                                "Draft editing must advance updated_at");
        }

        @Test
        void borrowerCanCancelDraftApplication() throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(applicationId))
                                .andExpect(jsonPath("$.status").value("CANCELLED"));

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @Test
        void borrowerCanCancelSubmittedApplication() throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("SUBMITTED"));

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @Test
        void borrowerCannotCancelApplicationTwice() throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk());

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isConflict());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @Test
        void borrowerCannotCancelAnotherBorrowersApplication()
                        throws Exception {

                String tokenA = registerAndLogin(newEmail());
                String tokenB = registerAndLogin(newEmail());

                String applicationId = createApplication(tokenA);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + tokenB))
                                .andExpect(status().isNotFound());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + tokenA))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("DRAFT"));
        }

        @Test
        void cancellationUpdatesAuditTimestamp() throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                String beforeResponse = mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String oldTimestamp = JsonPath.read(beforeResponse, "$.updatedAt");

                String afterResponse = mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"))
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String newTimestamp = JsonPath.read(afterResponse, "$.updatedAt");

                assertTrue(
                                java.time.OffsetDateTime.parse(newTimestamp)
                                                .isAfter(
                                                                java.time.OffsetDateTime.parse(oldTimestamp)),
                                "Cancellation must advance updated_at");
        }

        @Test
        void cancelledApplicationCannotBeEditedOrSubmitted()
                        throws Exception {

                String token = registerAndLogin(newEmail());
                String applicationId = createApplication(token);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"));

                mockMvc.perform(patch(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {
                                                    "requestedAmount": 99999.00
                                                }
                                                """))
                                .andExpect(status().isConflict());

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/submit",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isConflict());

                mockMvc.perform(get(
                                "/api/loan-applications/{id}",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CANCELLED"))
                                .andExpect(jsonPath("$.requestedAmount")
                                                .value(125000.75));
        }

        @Test
        void unauthenticatedCancellationIsRejected()
                        throws Exception {

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                UUID.randomUUID()))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void disabledBorrowerCannotCancelApplication()
                        throws Exception {

                String email = newEmail();
                String token = registerAndLogin(email);
                String applicationId = createApplication(token);

                UserAccount account = userAccountRepository
                                .findByEmail(email)
                                .orElseThrow();

                account.setStatus("DISABLED");
                userAccountRepository.saveAndFlush(account);

                mockMvc.perform(post(
                                "/api/loan-applications/{id}/cancel",
                                applicationId)
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isForbidden());

                // Disabled account cannot read applications through the API.
                // Verify the application remains unchanged directly in PostgreSQL.
                assertEquals(
                                "DRAFT",
                                loanApplicationRepository.findById(
                                                UUID.fromString(applicationId))
                                                .orElseThrow()
                                                .getStatus());
        }

}
