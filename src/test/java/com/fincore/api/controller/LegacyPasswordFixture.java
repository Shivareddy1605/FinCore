
package com.fincore.api.controller;

import com.fincore.api.dto.LoginRequest;
import com.fincore.api.dto.LoginResponse;
import com.fincore.api.dto.RegisterRequest;
import com.fincore.api.dto.RegisterResponse;
import com.fincore.api.service.AuthService;
import com.fincore.api.service.ClientAddressResolver;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// Test-only adapter for the original password and rate-limit regression suite.
@RestController
@RequestMapping("/api/auth")
public class LegacyPasswordFixture {

    private final AuthService authService;
    private final ClientAddressResolver clientAddressResolver;

    public LegacyPasswordFixture(
            AuthService authService,
            ClientAddressResolver clientAddressResolver) {

        this.authService = authService;
        this.clientAddressResolver = clientAddressResolver;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(
            @Valid @RequestBody RegisterRequest request) {

        UUID userId = authService.register(request);

        RegisterResponse response = new RegisterResponse(
                userId,
                "Account registered successfully");

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {

        String clientAddress = clientAddressResolver.resolve(httpRequest);

        LoginResponse response = authService.login(request, clientAddress);
        return ResponseEntity.ok(response);
    }

}
