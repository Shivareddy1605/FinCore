
package com.fincore.api;

import com.fincore.api.entity.LoanApplication;
import com.fincore.api.entity.LoanApplicationDecision;
import com.fincore.api.entity.UserAccount;
import com.fincore.api.repository.LoanApplicationDecisionRepository;
import com.fincore.api.repository.LoanApplicationRepository;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.service.JwtService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanDecisionControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private LoanApplicationRepository loanRepository;

    @Autowired
    private LoanApplicationDecisionRepository decisionRepository;

    @Autowired
    private JwtService jwtService;

    private UserAccount createUser(String role, String status) {
        UserAccount user = new UserAccount(UUID.randomUUID());

        user.setEmail(
                "decision-api-" + UUID.randomUUID() + "@example.com");
        user.setPasswordHash("test-password-hash");
        user.setRole(role);
        user.setStatus(status);

        return userAccountRepository.saveAndFlush(user);
    }

    private UUID createApplication(UUID borrowerId, String status) {
        LoanApplication application =
                new LoanApplication(UUID.randomUUID());

        application.setBorrowerId(borrowerId);
        application.setRequestedAmount(
                new BigDecimal("50000.00"));
        application.setRequestedTenureMonths(12);
        application.setPurpose("Prototype application");
        application.setStatus(status);

        return loanRepository.saveAndFlush(application).getId();
    }

    private String tokenFor(UserAccount user) {
        return jwtService.generateToken(user);
    }

    private String decisionJson(String decision, String reason) {
        return """
                {
                  "decision": "%s",
                  "reason": "%s"
                }
                """.formatted(decision, reason);
    }

    private String endpoint(UUID applicationId) {
        return "/api/operations/loan-applications/"
                + applicationId + "/decision";
    }

    @Test
    void operationsStaffCanApproveWithAudit() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "Prototype review completed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        LoanApplicationDecision audit =
                decisionRepository.findByApplicationId(id).orElseThrow();

        assertEquals("APPROVED", audit.getDecision());
        assertEquals(staff.getId(), audit.getDecidedBy());
        assertEquals("Prototype review completed", audit.getReason());
    }

    @Test
    void adminCanRejectWithAudit() throws Exception {
        UserAccount admin = createUser("ADMIN", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "REJECTED", "Information incomplete")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        LoanApplicationDecision audit =
                decisionRepository.findByApplicationId(id).orElseThrow();

        assertEquals("REJECTED", audit.getDecision());
        assertEquals(admin.getId(), audit.getDecidedBy());
    }

    @Test
    void borrowerCannotMakeDecision() throws Exception {
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(borrower))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "Unauthorized request")))
                .andExpect(status().isForbidden());

        assertFalse(decisionRepository.existsByApplicationId(id));
    }

    @Test
    void disabledStaffCannotMakeDecision() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "DISABLED");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "Disabled staff attempt")))
                .andExpect(status().isForbidden());

        assertFalse(decisionRepository.existsByApplicationId(id));
    }

    @Test
    void submittedApplicationCannotBeApproved() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "SUBMITTED");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "Skipped review")))
                .andExpect(status().isConflict());

        assertFalse(decisionRepository.existsByApplicationId(id));
    }

    @Test
    void secondDecisionReturnsConflict() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");
        String token = tokenFor(staff);

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "First decision")))
                .andExpect(status().isOk());

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "REJECTED", "Second decision")))
                .andExpect(status().isConflict());

        assertEquals(
                "APPROVED",
                decisionRepository.findByApplicationId(id)
                        .orElseThrow().getDecision());
    }

    @Test
    void missingReasonReturnsBadRequest() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"decision":"APPROVED"}
                        """))
                .andExpect(status().isBadRequest());

        assertFalse(decisionRepository.existsByApplicationId(id));
    }

    @Test
    void invalidDecisionReturnsBadRequest() throws Exception {
        UserAccount staff = createUser("OPERATIONS", "ACTIVE");
        UserAccount borrower = createUser("BORROWER", "ACTIVE");
        UUID id = createApplication(borrower.getId(), "UNDER_REVIEW");

        mockMvc.perform(post(endpoint(id))
                .header("Authorization", "Bearer " + tokenFor(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "DISBURSED", "Unsupported decision")))
                .andExpect(status().isBadRequest());

        assertFalse(decisionRepository.existsByApplicationId(id));
    }

    @Test
    void unauthenticatedDecisionIsRejected() throws Exception {
        mockMvc.perform(post(endpoint(UUID.randomUUID()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(decisionJson(
                        "APPROVED", "Unauthenticated request")))
                .andExpect(status().isUnauthorized());
    }

@Test
void nonexistentApplicationReturnsNotFound()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");

    mockMvc.perform(post(endpoint(UUID.randomUUID()))
            .header("Authorization",
                    "Bearer " + tokenFor(staff))
            .contentType(MediaType.APPLICATION_JSON)
            .content(decisionJson(
                    "APPROVED",
                    "Valid review explanation")))
            .andExpect(status().isNotFound());
}

@Test
void blankDecisionReasonReturnsBadRequest()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(
            borrower.getId(), "UNDER_REVIEW");

    mockMvc.perform(post(endpoint(id))
            .header("Authorization",
                    "Bearer " + tokenFor(staff))
            .contentType(MediaType.APPLICATION_JSON)
            .content(decisionJson("APPROVED", "   ")))
            .andExpect(status().isBadRequest());

    assertFalse(
            decisionRepository.existsByApplicationId(id)
    );

    assertEquals(
            "UNDER_REVIEW",
            loanRepository.findById(id)
                    .orElseThrow().getStatus()
    );
}

@Test
void malformedJsonReturnsBadRequest()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(
            borrower.getId(), "UNDER_REVIEW");

    mockMvc.perform(post(endpoint(id))
            .header("Authorization",
                    "Bearer " + tokenFor(staff))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{invalid-json"))
            .andExpect(status().isBadRequest());

    assertFalse(
            decisionRepository.existsByApplicationId(id)
    );
}

@Test
void oversizedDecisionReasonReturnsBadRequest()
        throws Exception {

    UserAccount staff = createUser("OPERATIONS", "ACTIVE");
    UserAccount borrower = createUser("BORROWER", "ACTIVE");

    UUID id = createApplication(
            borrower.getId(), "UNDER_REVIEW");

    String longReason = "A".repeat(1001);

    mockMvc.perform(post(endpoint(id))
            .header("Authorization",
                    "Bearer " + tokenFor(staff))
            .contentType(MediaType.APPLICATION_JSON)
            .content(decisionJson(
                    "APPROVED", longReason)))
            .andExpect(status().isBadRequest());

    assertFalse(
            decisionRepository.existsByApplicationId(id)
    );
}

}
