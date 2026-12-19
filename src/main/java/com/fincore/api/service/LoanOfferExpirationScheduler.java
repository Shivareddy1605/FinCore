package com.fincore.api.service;

import com.fincore.api.repository.LoanOfferRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Component
@ConditionalOnProperty(
        prefix = "fincore.loan-offer.expiration",
        name = "enabled",
        havingValue = "true")
public class LoanOfferExpirationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(LoanOfferExpirationScheduler.class);

    private final LoanOfferRepository offerRepository;
    private final LoanOfferService offerService;
    private final int batchSize;

    public LoanOfferExpirationScheduler(
            LoanOfferRepository offerRepository,
            LoanOfferService offerService,
            @Value("${fincore.loan-offer.expiration.batch-size:100}") int batchSize) {

        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("Expiration batch size must be 1–500");
        }

        this.offerRepository = offerRepository;
        this.offerService = offerService;
        this.batchSize = batchSize;
    }

    // No enclosing transaction: each service call commits or rolls back separately.
    @Scheduled(
            fixedDelayString = "${fincore.loan-offer.expiration.delay-ms:60000}",
            initialDelayString = "${fincore.loan-offer.expiration.initial-delay-ms:30000}")
    public void expireDueOffers() {
        List<UUID> due;
        try {
            due = offerRepository.findDueExpirationIds(batchSize);
        } catch (RuntimeException exception) {
            log.error("Unable to select due loan offers; will retry next cycle", exception);
            return;
        }

        int expired = 0;
        int skipped = 0;
        int failed = 0;

        for (UUID offerId : due) {
            try {
                offerService.expireAutomatically(offerId);
                expired++;
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().equals(HttpStatus.CONFLICT)
                        || exception.getStatusCode().equals(HttpStatus.NOT_FOUND)) {
                    skipped++;
                } else {
                    failed++;
                    log.warn("Automatic expiration rejected for offer {}: {}",
                            offerId, exception.getStatusCode());
                }
            } catch (RuntimeException exception) {
                failed++;
                log.error("Automatic expiration failed for offer {}", offerId, exception);
            }
        }

        if (!due.isEmpty()) {
            log.info("Loan offer expiration batch: expired={}, skipped={}, failed={}",
                    expired, skipped, failed);
        }
    }
}
