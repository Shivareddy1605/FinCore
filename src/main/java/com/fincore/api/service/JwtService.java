
package com.fincore.api.service;

import com.fincore.api.config.SystemActorIdentity;
import com.fincore.api.entity.UserAccount;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class JwtService {

    private final JwtEncoder jwtEncoder;
    private final String issuer;
    private final long expirationMinutes;

    public JwtService(
            JwtEncoder jwtEncoder,
            @Value("${fincore.jwt.issuer}") String issuer,
            @Value("${fincore.jwt.expiration-minutes}")
            long expirationMinutes) {

        if (expirationMinutes < 1
                || expirationMinutes > 60) {

            throw new IllegalArgumentException(
                    "JWT expiration must be between 1 and 60 minutes"
            );
        }

        this.jwtEncoder = jwtEncoder;
        this.issuer = issuer;
        this.expirationMinutes = expirationMinutes;
    }

    public String generateToken(UserAccount user) {

        // ==========================================
        // SYSTEM TOKEN ISSUANCE PROTECTION
        // ==========================================

        if (SystemActorIdentity.isSystemAccount(
                user.getId(),
                user.getRole())) {

            throw new IllegalArgumentException(
                    "System accounts cannot receive JWT tokens"
            );
        }

        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(
                        now.plus(
                                expirationMinutes,
                                ChronoUnit.MINUTES
                        )
                )
                .claim("role", user.getRole())
                .claim("ver",user.getTokenVersion())
                .build();

        JwsHeader header =
                JwsHeader.with(MacAlgorithm.HS256)
                        .build();

        return jwtEncoder.encode(
                JwtEncoderParameters.from(
                        header,
                        claims
                )
        ).getTokenValue();
    }
}
