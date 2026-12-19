
package com.fincore.api.repository;

import com.fincore.api.entity.LoanOffer;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
    Optional<LoanOffer>
            findFirstByApplicationIdOrderByVersionDesc(
                    UUID applicationId
            );

    // Retrieve and exclusively lock a loan offer
    // during a lifecycle transaction.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT offer
            FROM LoanOffer offer
            WHERE offer.id = :offerId
            """)
    Optional<LoanOffer> findByIdForUpdate(
            @Param("offerId") UUID offerId
    );
    // Select bounded work using PostgreSQL's own clock. Locking and
    // eligibility checks are performed in the transactional service.
    @Query(value = """
            SELECT id
            FROM loan_offers
            WHERE status = 'ISSUED'
              AND expires_at IS NOT NULL
              AND expires_at <= statement_timestamp()
            ORDER BY expires_at, id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueExpirationIds(@Param("batchSize") int batchSize);
}
