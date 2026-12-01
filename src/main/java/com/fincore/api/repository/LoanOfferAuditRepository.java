
package com.fincore.api.repository;

import com.fincore.api.entity.LoanOfferAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LoanOfferAuditRepository
        extends JpaRepository<LoanOfferAudit, UUID> {

    // Retrieve the audit history of a specific offer.
    List<LoanOfferAudit> findByOfferIdOrderByPerformedAtDesc(
            UUID offerId
    );

    // Retrieve actions performed by a particular account.
    List<LoanOfferAudit> findByPerformedByOrderByPerformedAtDesc(
            UUID performedBy
    );

    // Check whether a specific action has been recorded.
    boolean existsByOfferIdAndAction(
            UUID offerId,
            String action
    );
}
