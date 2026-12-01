
package com.fincore.api.repository;

import com.fincore.api.entity.LoanApplication;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanApplicationRepository
                extends JpaRepository<LoanApplication, UUID> {
        Page<LoanApplication> findByStatus(
                        String status,
                        Pageable pageable);

        List<LoanApplication> findByBorrowerId(UUID borrowerId);

        Optional<LoanApplication> findByIdAndBorrowerId(
                        UUID id,
                        UUID borrowerId);

        @Modifying(flushAutomatically = true, clearAutomatically = true)
        @Query(value = """
                        UPDATE loan_applications
                        SET status = 'SUBMITTED',
                            updated_at = clock_timestamp()
                        WHERE id = :applicationId
                          AND borrower_id = :borrowerId
                          AND status = 'DRAFT'
                        """, nativeQuery = true)
        int submitDraft(
                        @Param("applicationId") UUID applicationId,
                        @Param("borrowerId") UUID borrowerId);

        @Modifying(flushAutomatically = true, clearAutomatically = true)
        @Query(value = """
                        UPDATE loan_applications
                        SET requested_amount = COALESCE(
                                CAST(:amount AS NUMERIC(15, 2)),
                                requested_amount
                            ),
                            requested_tenure_months = COALESCE(
                                CAST(:tenure AS INTEGER),
                                requested_tenure_months
                            ),
                            purpose = COALESCE(
                                CAST(:purpose AS VARCHAR),
                                purpose
                            ),
                            updated_at = clock_timestamp()
                        WHERE id = :applicationId
                          AND borrower_id = :borrowerId
                          AND status = 'DRAFT'
                        """, nativeQuery = true)
        int updateDraft(
                        @Param("applicationId") UUID applicationId,
                        @Param("borrowerId") UUID borrowerId,
                        @Param("amount") java.math.BigDecimal amount,
                        @Param("tenure") Integer tenure,
                        @Param("purpose") String purpose);

        @Modifying(flushAutomatically = true, clearAutomatically = true)
        @Query(value = """
                        UPDATE loan_applications
                        SET status = 'CANCELLED',
                            updated_at = clock_timestamp()
                        WHERE id = :applicationId
                          AND borrower_id = :borrowerId
                          AND status IN ('DRAFT', 'SUBMITTED')
                        """, nativeQuery = true)
        int cancelApplication(
                        @Param("applicationId") UUID applicationId,
                        @Param("borrowerId") UUID borrowerId);

@Modifying(
        flushAutomatically = true,
        clearAutomatically = true
)
@Query(
        value = """
                UPDATE loan_applications
                SET status = 'UNDER_REVIEW',
                    updated_at = clock_timestamp()
                WHERE id = :applicationId
                  AND status = 'SUBMITTED'
                """,
        nativeQuery = true
)
int startReview(
        @Param("applicationId") UUID applicationId
);

@Modifying(
        flushAutomatically = true,
        clearAutomatically = true
)
@Query(
        value = """
                UPDATE loan_applications
                SET status = :decision,
                    updated_at = clock_timestamp()
                WHERE id = :applicationId
                  AND status = 'UNDER_REVIEW'
                  AND :decision IN ('APPROVED', 'REJECTED')
                """,
        nativeQuery = true
)
int recordFinalDecision(
        @Param("applicationId") UUID applicationId,
        @Param("decision") String decision
);
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("""
       SELECT a
       FROM LoanApplication a
       WHERE a.id = :applicationId
       """)
Optional<LoanApplication> findByIdForUpdate(
        @Param("applicationId") UUID applicationId
);

}
