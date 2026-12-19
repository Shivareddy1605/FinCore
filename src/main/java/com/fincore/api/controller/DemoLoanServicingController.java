package com.fincore.api.controller;

import com.fincore.api.dto.DemoServicingResponse;
import com.fincore.api.service.DemoLoanServicingService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DemoLoanServicingController {

    private final DemoLoanServicingService service;

    public DemoLoanServicingController(DemoLoanServicingService service) {
        this.service = service;
    }

    @GetMapping("/loan-offers/{offerId}/demo-servicing")
    public DemoServicingResponse findMine(@AuthenticationPrincipal Jwt jwt,
                                          @PathVariable UUID offerId) {
        return service.findMine(UUID.fromString(jwt.getSubject()), offerId);
    }

    @GetMapping("/operations/loan-applications/{applicationId}/offers/{offerId}/demo-servicing")
    public DemoServicingResponse findForStaff(@AuthenticationPrincipal Jwt jwt,
                                             @PathVariable UUID applicationId,
                                             @PathVariable UUID offerId) {
        return service.findForStaff(UUID.fromString(jwt.getSubject()), applicationId, offerId);
    }

    @PostMapping("/operations/loan-applications/{applicationId}/offers/{offerId}/demo-servicing/disburse")
    public DemoServicingResponse disburse(@AuthenticationPrincipal Jwt jwt,
                                         @PathVariable UUID applicationId,
                                         @PathVariable UUID offerId) {
        return service.recordDisbursement(UUID.fromString(jwt.getSubject()), applicationId, offerId);
    }

    @PostMapping("/operations/loan-applications/{applicationId}/offers/{offerId}/demo-servicing/installments/{installmentNumber}")
    public DemoServicingResponse recordInstallment(@AuthenticationPrincipal Jwt jwt,
                                                  @PathVariable UUID applicationId,
                                                  @PathVariable UUID offerId,
                                                  @PathVariable int installmentNumber) {
        return service.recordInstallment(UUID.fromString(jwt.getSubject()), applicationId,
                offerId, installmentNumber);
    }
}
