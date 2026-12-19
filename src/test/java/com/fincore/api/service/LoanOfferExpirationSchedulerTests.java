package com.fincore.api.service;

import com.fincore.api.repository.LoanOfferRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class LoanOfferExpirationSchedulerTests {

    private final LoanOfferRepository repository = mock(LoanOfferRepository.class);
    private final LoanOfferService service = mock(LoanOfferService.class);
    private final LoanOfferExpirationScheduler scheduler =
            new LoanOfferExpirationScheduler(repository, service, 100);

    @Test
    void emptyBatchDoesNotMutateOffers() {
        when(repository.findDueExpirationIds(100)).thenReturn(List.of());
        scheduler.expireDueOffers();
        verifyNoInteractions(service);
    }

    @Test
    void processesEverySelectedOffer() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(repository.findDueExpirationIds(100)).thenReturn(List.of(first, second));

        scheduler.expireDueOffers();

        verify(service).expireAutomatically(first);
        verify(service).expireAutomatically(second);
    }

    @Test
    void conflictDoesNotPreventNextOfferProcessing() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(repository.findDueExpirationIds(100)).thenReturn(List.of(first, second));
        when(service.expireAutomatically(first))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        scheduler.expireDueOffers();

        verify(service).expireAutomatically(second);
    }

    @Test
    void databaseFailureDoesNotPreventNextOfferProcessing() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(repository.findDueExpirationIds(100)).thenReturn(List.of(first, second));
        when(service.expireAutomatically(first)).thenThrow(new IllegalStateException("test failure"));

        scheduler.expireDueOffers();

        verify(service).expireAutomatically(second);
    }

    @Test
    void failedSelectionDoesNotInvokeExpiration() {
        when(repository.findDueExpirationIds(100))
                .thenThrow(new IllegalStateException("test selection failure"));

        scheduler.expireDueOffers();

        verifyNoInteractions(service);
    }

    @Test
    void rejectsInvalidBatchSizes() {
        assertThrows(IllegalArgumentException.class,
                () -> new LoanOfferExpirationScheduler(repository, service, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new LoanOfferExpirationScheduler(repository, service, 501));
    }
}
