
package com.fincore.api.repository;

import com.fincore.api.entity.LoanApplicationDecision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LoanApplicationDecisionRepository
        extends JpaRepository<LoanApplicationDecision, UUID> {

    Optional<LoanApplicationDecision> findByApplicationId(
            UUID applicationId
    );

    boolean existsByApplicationId(UUID applicationId);
}
