
package com.fincore.api;

import com.fincore.api.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtEncoder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class JwtServiceTests {

    @Test
    void zeroExpirationMinutesShouldBeRejected() {

        JwtEncoder encoder = mock(JwtEncoder.class);

        assertThrows(
                IllegalArgumentException.class,
                () -> new JwtService(encoder, "fincore-api", 0)
        );
    }

    @Test
    void expirationAboveMaximumShouldBeRejected() {

        JwtEncoder encoder = mock(JwtEncoder.class);

        assertThrows(
                IllegalArgumentException.class,
                () -> new JwtService(encoder, "fincore-api", 61)
        );
    }


// ==========================================
// TEST 3: SYSTEM TOKEN GENERATION REJECTION
// ==========================================

@Test
void systemRoleCannotReceiveJwtToken() {

    assertSystemTokenGenerationRejected(
            java.util.UUID.randomUUID(),
            "SYSTEM"
    );
}


// ==========================================
// TEST 4: RESERVED UUID TOKEN REJECTION
// ==========================================

@Test
void reservedSystemUuidCannotReceiveAdminToken() {

    assertSystemTokenGenerationRejected(
            com.fincore.api.config.SystemActorIdentity.ID,
            "ADMIN"
    );
}


// ==========================================
// TEST 5: DEDICATED SYSTEM IDENTITY
// ==========================================

@Test
void dedicatedSystemActorCannotReceiveJwtToken() {

    assertSystemTokenGenerationRejected(
            com.fincore.api.config.SystemActorIdentity.ID,
            "SYSTEM"
    );
}


// ==========================================
// SYSTEM TOKEN GENERATION ASSERTION
// ==========================================

private void assertSystemTokenGenerationRejected(
        java.util.UUID accountId,
        String role) {

    JwtEncoder encoder =
            mock(JwtEncoder.class);

    JwtService jwtService =
            new JwtService(
                    encoder,
                    "fincore-api",
                    30
            );

    com.fincore.api.entity.UserAccount account =
            new com.fincore.api.entity.UserAccount(
                    accountId
            );

    account.setRole(role);

    account.setStatus("ACTIVE");

    IllegalArgumentException exception =
            assertThrows(
                    IllegalArgumentException.class,
                    () -> jwtService.generateToken(account)
            );

    org.junit.jupiter.api.Assertions.assertEquals(
            "System accounts cannot receive JWT tokens",
            exception.getMessage()
    );

    org.mockito.Mockito.verifyNoInteractions(
            encoder
    );
}

}
