
package com.fincore.api.repository;

import com.fincore.api.entity.LoanOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanOfferRepository
        extends JpaRepository<LoanOffer, UUID> {

    // Retrieve all offer versions for an application,
    // starting with the latest version.
    List<LoanOffer> findByApplicationIdOrderByVersionDesc(
            UUID applicationId
    );

    // Retrieve an exact offer version.
    Optional<LoanOffer> findByApplicationIdAndVersion(
            UUID applicationId,
            Integer version
    );

    // Find the latest offer version.
    Optional<LoanOffer> findFirstByApplicationIdOrderByVersionDesc(
            UUID applicationId
    );
}
