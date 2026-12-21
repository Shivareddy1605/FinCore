
package com.fincore.api.config;

import java.util.Base64;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration
public class JwtConfig {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate database;


    @Bean
    public SecretKey jwtSecretKey(
            @Value("${fincore.jwt.secret}")
            String encodedSecret) {

        byte[] keyBytes =
                Base64.getDecoder().decode(encodedSecret);

        if (keyBytes.length < 32) {

            throw new IllegalArgumentException(
                    "JWT secret must be at least 256 bits");
        }

        return new SecretKeySpec(
                keyBytes,
                "HmacSHA256"
        );
    }

    @Bean
    public JwtEncoder jwtEncoder(
            SecretKey jwtSecretKey) {

        return new NimbusJwtEncoder(
                new ImmutableSecret<>(jwtSecretKey)
        );
    }

    @Bean
    public JwtDecoder jwtDecoder(
            SecretKey jwtSecretKey,
            @Value("${fincore.jwt.issuer}")
            String issuer) {

        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        // Existing timestamp and issuer validation.

        OAuth2TokenValidator<Jwt> standardValidator =
                JwtValidators.createDefaultWithIssuer(
                        issuer
                );

        // ==========================================
        // SYSTEM ACTOR JWT PROTECTION
        // ==========================================

        OAuth2TokenValidator<Jwt> systemActorValidator =
                token -> {

                    UUID subject;

                    try {

                        subject = UUID.fromString(
                                token.getSubject()
                        );

                    } catch (
                            IllegalArgumentException
                            | NullPointerException exception) {

                        return OAuth2TokenValidatorResult.failure(
                                new OAuth2Error(
                                        "invalid_token",
                                        "Invalid token subject",
                                        null
                                )
                        );
                    }

                    String role =
                            token.getClaimAsString("role");

                    if (SystemActorIdentity.isSystemAccount(
                            subject,
                            role)) {

                        return OAuth2TokenValidatorResult.failure(
                                new OAuth2Error(
                                        "invalid_token",
                                        "System authentication is not permitted",
                                        null
                                )
                        );
                    }

                    Object version=token.getClaims().getOrDefault("ver",0);
                    if (!(version instanceof Number n) || Boolean.TRUE.equals(database.queryForObject(
                            "SELECT EXISTS(SELECT 1 FROM user_accounts WHERE id=? AND token_version<>?)",
                            Boolean.class, subject, n.longValue()))) {
                        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                    }
                    return OAuth2TokenValidatorResult.success();
                };

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        standardValidator,
                        systemActorValidator
                )
        );

        return decoder;
    }
}
