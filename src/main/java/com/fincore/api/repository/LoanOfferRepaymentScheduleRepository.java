
package com.fincore.api.repository;

import com.fincore.api.entity.LoanOfferRepaymentSchedule;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface LoanOfferRepaymentScheduleRepository
        extends JpaRepository<LoanOfferRepaymentSchedule, UUID> {

    List<LoanOfferRepaymentSchedule>
            findByOfferIdOrderByInstallmentNumberAsc(
                    UUID offerId);

    long countByOfferId(UUID offerId);

    boolean existsByOfferId(UUID offerId);
}
