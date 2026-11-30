
package com.fincore.api.controller;

import com.fincore.api.dto.CreateLoanApplicationRequest;
import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.service.LoanApplicationService;
import com.fincore.api.dto.UpdateLoanApplicationRequest;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/loan-applications")
public class LoanApplicationController {

        private final LoanApplicationService loanApplicationService;

        public LoanApplicationController(
                        LoanApplicationService loanApplicationService) {
                this.loanApplicationService = loanApplicationService;
        }

        @PostMapping
        public ResponseEntity<LoanApplicationResponse> create(
                        @AuthenticationPrincipal Jwt jwt,
                        @Valid @RequestBody CreateLoanApplicationRequest request) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                LoanApplicationResponse response = loanApplicationService.create(borrowerId, request);

                return ResponseEntity
                                .status(HttpStatus.CREATED)
                                .body(response);
        }

        @GetMapping
        public List<LoanApplicationResponse> findMine(
                        @AuthenticationPrincipal Jwt jwt) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                return loanApplicationService.findMine(borrowerId);
        }

        @GetMapping("/{applicationId}")
        public LoanApplicationResponse findMineById(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                return loanApplicationService.findMineById(
                                borrowerId,
                                applicationId);
        }

        @PostMapping("/{applicationId}/submit")
        public ResponseEntity<LoanApplicationResponse> submit(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                LoanApplicationResponse response = loanApplicationService.submit(
                                borrowerId,
                                applicationId);

                return ResponseEntity.ok(response);
        }

        @PatchMapping("/{applicationId}")
        public ResponseEntity<LoanApplicationResponse> updateDraft(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId,
                        @Valid @RequestBody UpdateLoanApplicationRequest request) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                LoanApplicationResponse response = loanApplicationService.updateDraft(
                                borrowerId,
                                applicationId,
                                request);

                return ResponseEntity.ok(response);
        }

        @PostMapping("/{applicationId}/cancel")
        public ResponseEntity<LoanApplicationResponse> cancel(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId) {

                UUID borrowerId = UUID.fromString(jwt.getSubject());

                LoanApplicationResponse response = loanApplicationService.cancel(
                                borrowerId,
                                applicationId);

                return ResponseEntity.ok(response);
        }

}
