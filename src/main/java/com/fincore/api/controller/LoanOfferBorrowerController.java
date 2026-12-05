
package com.fincore.api.controller;

import com.fincore.api.dto.LoanOfferResponse;
import com.fincore.api.dto.LoanOfferScheduleResponse;
import com.fincore.api.entity.LoanOffer;

import com.fincore.api.service.LoanOfferService;
import com.fincore.api.service.LoanOfferQueryService;

import org.springframework.http.ResponseEntity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class LoanOfferBorrowerController {

    private final LoanOfferService offerService;

    private final LoanOfferQueryService queryService;

    public LoanOfferBorrowerController(
            LoanOfferService offerService,
            LoanOfferQueryService queryService) {

        this.offerService = offerService;

        this.queryService = queryService;
    }

    // ==========================================
    // LIST BORROWER'S VISIBLE LOAN OFFERS
    // ==========================================

    @GetMapping(
            "/loan-applications/{applicationId}/offers"
    )
    public List<LoanOfferResponse> findMine(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId) {

        UUID borrowerId =
                UUID.fromString(jwt.getSubject());

        return queryService.findMine(
                borrowerId,
                applicationId
        );
    }

    // ==========================================
    // RETRIEVE INDIVIDUAL LOAN OFFER
    // ==========================================

    @GetMapping("/loan-offers/{offerId}")
    public LoanOfferResponse findMineById(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID offerId) {

        UUID borrowerId =
                UUID.fromString(jwt.getSubject());

        return queryService.findMineById(
                borrowerId,
                offerId
        );
    }

    // ==========================================
    // RETRIEVE REPAYMENT SCHEDULE
    // ==========================================

    @GetMapping("/loan-offers/{offerId}/schedule")
    public LoanOfferScheduleResponse findMySchedule(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID offerId) {

        UUID borrowerId =
                UUID.fromString(jwt.getSubject());

        return queryService.findMySchedule(
                borrowerId,
                offerId
        );
    }

    // ==========================================
    // ACCEPT LOAN OFFER
    // ==========================================

    @PostMapping("/loan-offers/{offerId}/accept")
    public ResponseEntity<LoanOfferResponse> acceptOffer(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID offerId) {

        UUID borrowerId =
                UUID.fromString(jwt.getSubject());

        LoanOffer acceptedOffer =
                offerService.acceptOffer(
                        borrowerId,
                        offerId
                );

        return ResponseEntity.ok(
                toResponse(acceptedOffer)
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
