
package com.fincore.api.controller;

import com.fincore.api.dto.LoanApplicationResponse;
import com.fincore.api.dto.LoanDecisionRequest;

import com.fincore.api.service.LoanOperationsService;
import com.fincore.api.service.LoanDecisionService;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/operations/loan-applications")
public class LoanOperationsController {

        private final LoanOperationsService loanOperationsService;

        private final LoanDecisionService loanDecisionService;

        public LoanOperationsController(
                        LoanOperationsService loanOperationsService,
                        LoanDecisionService loanDecisionService) {

                this.loanOperationsService = loanOperationsService;
                this.loanDecisionService = loanDecisionService;
        }

        @GetMapping("/submitted")
        public Page<LoanApplicationResponse> findSubmitted(
                        @AuthenticationPrincipal Jwt jwt,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "20") int size) {

                if (page < 0 || size < 1 || size > 100) {

                        throw new ResponseStatusException(
                                        HttpStatus.BAD_REQUEST,
                                        "Page must be non-negative and size must be between 1 and 100");
                }

                UUID staffId = UUID.fromString(jwt.getSubject());

                PageRequest pageable = PageRequest.of(
                                page,
                                size,
                                Sort.by(
                                                Sort.Direction.DESC,
                                                "createdAt").and(Sort.by("id")));

                return loanOperationsService.findSubmittedApplications(
                                staffId,
                                pageable);
        }

        @PostMapping("/{applicationId}/start-review")
        public LoanApplicationResponse startReview(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId) {

                UUID staffId = UUID.fromString(jwt.getSubject());

                return loanOperationsService.startReview(
                                staffId,
                                applicationId);
        }

        @PostMapping(value = "/{applicationId}/decision", consumes = MediaType.APPLICATION_JSON_VALUE)
        public LoanApplicationResponse recordDecision(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId,
                        @Valid @RequestBody LoanDecisionRequest request) {

                UUID staffId = UUID.fromString(jwt.getSubject());

                return loanDecisionService.recordDecision(
                                staffId,
                                applicationId,
                                request.decision(),
                                request.reason());
        }

        @GetMapping
        public Page<LoanApplicationResponse> findApplications(
                        @AuthenticationPrincipal Jwt jwt,
                        @RequestParam(defaultValue = "SUBMITTED") String status,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "20") int size) {

                if (page < 0 || size < 1 || size > 100) {
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_REQUEST,
                                        "Invalid pagination parameters");
                }

                UUID staffId = UUID.fromString(jwt.getSubject());

                PageRequest pageable = PageRequest.of(
                                page,
                                size,
                                Sort.by(Sort.Direction.DESC, "createdAt")
                                                .and(Sort.by("id")));

                return loanOperationsService.findApplicationsByStatus(
                                staffId,
                                status,
                                pageable);
        }

        @GetMapping("/{applicationId}")
        public LoanApplicationResponse findApplication(
                        @AuthenticationPrincipal Jwt jwt,
                        @PathVariable UUID applicationId) {

                UUID staffId = UUID.fromString(jwt.getSubject());

                return loanOperationsService.findApplicationById(
                                staffId,
                                applicationId);
        }
}
