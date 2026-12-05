
package com.fincore.api.controller;

import com.fincore.api.dto.CreateLoanOfferRequest;
import com.fincore.api.dto.LoanOfferResponse;
import com.fincore.api.entity.LoanOffer;

import com.fincore.api.service.LoanOfferService;
import com.fincore.api.service.LoanOfferQueryService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/operations")
public class LoanOfferOperationsController {

    private final LoanOfferService offerService;

    private final LoanOfferQueryService queryService;

    public LoanOfferOperationsController(
            LoanOfferService offerService,
            LoanOfferQueryService queryService) {

        this.offerService = offerService;

        this.queryService = queryService;
    }

    // ==========================================
    // CREATE DRAFT LOAN OFFER
    // ==========================================

    @PostMapping(
            value = "/loan-applications/{applicationId}/offers",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<LoanOfferResponse> createDraft(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @Valid @RequestBody CreateLoanOfferRequest request) {

        UUID staffId =
                UUID.fromString(jwt.getSubject());

        LoanOffer offer =
                offerService.createDraft(
                        staffId,
                        applicationId,
                        request.principalAmount(),
                        request.annualInterestRate(),
                        request.tenureMonths()
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(toResponse(offer));
    }

    // ==========================================
    // LIST ALL OFFER VERSIONS
    // ==========================================

    @GetMapping(
            "/loan-applications/{applicationId}/offers"
    )
    public List<LoanOfferResponse> findAllOffers(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId) {

        UUID staffId =
                UUID.fromString(jwt.getSubject());

        return queryService.findAllForStaff(
                staffId,
                applicationId
        );
    }

    // ==========================================
    // ISSUE LOAN OFFER
    // ==========================================

    @PostMapping(
            "/loan-offers/{offerId}/issue"
    )
    public ResponseEntity<LoanOfferResponse> issueOffer(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID offerId) {

        UUID staffId =
                UUID.fromString(jwt.getSubject());

        LoanOffer issuedOffer =
                offerService.issueOffer(
                        staffId,
                        offerId
                );

        return ResponseEntity.ok(
                toResponse(issuedOffer)
        );
    }

    // ==========================================
    // ENTITY TO RESPONSE DTO
    // ==========================================

    private LoanOfferResponse toResponse(
            LoanOffer offer) {

        return new LoanOfferResponse(
                offer.getId(),
                offer.getApplicationId(),
                offer.getVersion(),
                offer.getPrincipalAmount(),
                offer.getAnnualInterestRate(),
                offer.getTenureMonths(),
                offer.getTotalInterest(),
                offer.getTotalRepayment(),
                offer.getStatus(),
                offer.getCreatedAt()
        );
    }
}
