
package com.fincore.api.config;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

        @Bean
        public PasswordEncoder passwordEncoder() {

                return new BCryptPasswordEncoder();
        }

        @Bean
        public SecurityFilterChain securityFilterChain(
                        HttpSecurity http) throws Exception {

                http

                                // =====================================
                                // CSRF CONFIGURATION
                                // =====================================

                                .csrf(csrf -> csrf
                                                .ignoringRequestMatchers(
                                                                "/api/v1/auth/flow", "/api/auth/flow", "/api/auth/code", "/api/auth/reset", "/api/auth/register",
                                                                "/api/auth/login",

                                                                "/api/account/personal", "/api/account/end-sessions", "/api/account/profile", "/api/account/verify",
                                // Existing borrower endpoints.
                                                                "/api/loan-applications",
                                                                "/api/loan-applications/**",

                                                                // Existing operations endpoints.
                                                                "/api/operations/loan-applications/**",

                                                                // Loan offer lifecycle endpoints.
                                                                "/api/operations/loan-offers/*/issue",
                                                                "/api/operations/loan-offers/*/withdraw",
                                                                "/api/operations/loan-offers/*/expire",
                                                                "/api/loan-offers/*/accept")
        .ignoringRequestMatchers(
            org.springframework.security.web.servlet.util.matcher
                .PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.POST, "/api/customers"),
            org.springframework.security.web.servlet.util.matcher
                .PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.PUT, "/api/customers/*")))

                                // =====================================
                                // AUTHENTICATION
                                // =====================================

                                .authorizeHttpRequests(auth -> auth

                                                .dispatcherTypeMatchers(
                                                                DispatcherType.ERROR)
                                                .permitAll()

                                                .requestMatchers(
                                                                "/api/health", "/api/v1/auth/bootstrap", "/api/auth/bootstrap")
                                                .permitAll()

                                                .requestMatchers(
                                                                HttpMethod.POST,
                                                                "/api/v1/auth/flow", "/api/auth/flow", "/api/auth/code", "/api/auth/reset", "/api/auth/register",
                                                                "/api/auth/login")
                                                .permitAll()

                                                .anyRequest().authenticated())

                                // =====================================
                                // DISABLE BASIC AUTHENTICATION
                                // =====================================

                                .httpBasic(basic -> basic.disable())

                                // =====================================
                                // JWT RESOURCE SERVER
                                // =====================================

                                .oauth2ResourceServer(oauth2 -> oauth2
                                                .jwt(jwt -> {
                                                }));

                return http.build();
        }
}
