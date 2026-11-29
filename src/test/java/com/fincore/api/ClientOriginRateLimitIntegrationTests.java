
package com.fincore.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ClientOriginRateLimitIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    private String loginBody(String email, String password) {
        return """
                {
                    "email": "%s",
                    "password": "%s"
                }
                """.formatted(email, password);
    }

    private String uniqueEmail() {
        return "origin-test-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void clientIsBlockedAfterThirtyFailures() throws Exception {

        String blockedAddress = "192.0.2.101";
        String otherAddress = "192.0.2.102";

        for (int i = 0; i < 30; i++) {

            mockMvc.perform(post("/api/auth/login")
                    .with(request -> {
                        request.setRemoteAddr(blockedAddress);
                        return request;
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(blockedAddress);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                .andExpect(status().isTooManyRequests());

        // Another client address must remain independent.
        mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(otherAddress);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void successfulLoginsDoNotConsumeClientOriginLimit()
            throws Exception {

        String address = "192.0.2.103";
        String email = uniqueEmail();

        String validBody =
                loginBody(email, "FinCore@Test2026!");

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody))
                .andExpect(status().isCreated());

        // Successful requests must not consume the allowance.
        for (int i = 0; i < 35; i++) {

            mockMvc.perform(post("/api/auth/login")
                    .with(request -> {
                        request.setRemoteAddr(address);
                        return request;
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(validBody))
                    .andExpect(status().isOk());
        }

        // Thirty distinct failed credentials consume the allowance.
        for (int i = 0; i < 30; i++) {

            mockMvc.perform(post("/api/auth/login")
                    .with(request -> {
                        request.setRemoteAddr(address);
                        return request;
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                    .andExpect(status().isUnauthorized());
        }

        // Current strict client-origin policy also blocks valid logins.
        mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void spoofedForwardedHeadersCannotBypassOriginLimit()
            throws Exception {

        String actualAddress = "192.0.2.104";

        for (int i = 0; i < 30; i++) {

            mockMvc.perform(post("/api/auth/login")
                    .with(request -> {
                        request.setRemoteAddr(actualAddress);
                        return request;
                    })
                    .header("X-Forwarded-For", "203.0.113." + (i + 1))
                    .header("Forwarded", "for=203.0.113." + (i + 1))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(actualAddress);
                    return request;
                })
                .header("X-Forwarded-For", "203.0.113.250")
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(uniqueEmail(), "WrongPassword123!")))
                .andExpect(status().isTooManyRequests());
    }
}
