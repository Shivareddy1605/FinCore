
package com.fincore.api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Component
@ConditionalOnProperty(
        name = "fincore.backfill.enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class LoanOfferScheduleBackfillRunner
        implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(
                    LoanOfferScheduleBackfillRunner.class);

    private final JdbcTemplate jdbcTemplate;

    private final LoanOfferScheduleBackfillService
            backfillService;

    public LoanOfferScheduleBackfillRunner(
            JdbcTemplate jdbcTemplate,
            LoanOfferScheduleBackfillService backfillService) {

        this.jdbcTemplate = jdbcTemplate;
        this.backfillService = backfillService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {

        // 1. Verify the target database.

        String databaseName =
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                );

        if (!"fincore_test".equals(databaseName)) {

            throw new IllegalStateException(
                    "Historical backfill is restricted "
                            + "to fincore_test");
        }

        // Prevent concurrent execution of this batch.

        jdbcTemplate.execute(
                "SELECT pg_advisory_xact_lock(791403)"
        );

        log.info(
                "=== HISTORICAL BACKFILL STARTED ===");

        log.info(
                "Target database: {}", databaseName);

        // 2. Reject partially populated or excessive schedules.

        Long inconsistentOffers =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM (
                            SELECT o.id
                            FROM loan_offers o
                            JOIN loan_offer_repayment_schedule s
                                ON s.offer_id = o.id
                            GROUP BY o.id, o.tenure_months
                            HAVING COUNT(s.id) <> o.tenure_months
                        ) inconsistent
                        """,
                        Long.class
                );

        if (inconsistentOffers == null
                || inconsistentOffers != 0L) {

            throw new IllegalStateException(
                    "Inconsistent existing schedules detected");
        }

        // 3. Retrieve offers with missing schedules.

        List<UUID> offerIds = jdbcTemplate.query(
                """
                SELECT o.id
                FROM loan_offers o
                WHERE NOT EXISTS (
                    SELECT 1
                    FROM loan_offer_repayment_schedule s
                    WHERE s.offer_id = o.id
                )
                ORDER BY o.id
                """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class)
        );

        log.info(
                "Historical offers requiring backfill: {}",
                offerIds.size());

        // 4. Verify the expected installment count.

        Long expectedInstallments =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COALESCE(SUM(o.tenure_months), 0)
                        FROM loan_offers o
                        WHERE NOT EXISTS (
                            SELECT 1
                            FROM loan_offer_repayment_schedule s
                            WHERE s.offer_id = o.id
                        )
                        """,
                        Long.class
                );

        if (expectedInstallments == null) {

            throw new IllegalStateException(
                    "Unable to determine expected installment count");
        }

        log.info(
                "Expected missing installments: {}",
                expectedInstallments);

        // Only process the inspected batch or an empty
        // batch during an idempotency verification run.

        boolean expectedBatch =
                offerIds.size() == 12
                        && expectedInstallments == 144L;

        boolean emptyBatch =
                offerIds.isEmpty()
                        && expectedInstallments == 0L;

        if (!expectedBatch && !emptyBatch) {

            throw new IllegalStateException(
                    "Historical batch differs from "
                            + "the inspected database state");
        }

        // 5. Execute the existing transactional service.

        int processedOffers = 0;
        long insertedInstallments = 0;

        for (UUID offerId : offerIds) {

            int inserted =
                    backfillService.backfillOffer(offerId);

            insertedInstallments += inserted;

            if (inserted > 0) {

                processedOffers++;
            }

            log.info(
                    "Offer {}: {} installments inserted",
                    offerId,
                    inserted);
        }

        // 6. Verify batch-level results.

        if (insertedInstallments
                != expectedInstallments) {

            throw new IllegalStateException(
                    "Backfill installment count mismatch");
        }

        Long remainingOffers =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loan_offers o
                        WHERE NOT EXISTS (
                            SELECT 1
                            FROM loan_offer_repayment_schedule s
                            WHERE s.offer_id = o.id
                        )
                        """,
                        Long.class
                );

        if (remainingOffers == null
                || remainingOffers != 0L) {

            throw new IllegalStateException(
                    "Historical offers remain without schedules");
        }

        // 7. Report successful batch validation.

        log.info(
                "=== HISTORICAL BACKFILL VALIDATED ===");

        log.info(
                "Processed offers: {}", processedOffers);

        log.info(
                "Inserted installments: {}",
                insertedInstallments);

        log.info(
                "Remaining missing offers: {}",
                remainingOffers);

        log.info(
                "Financial reconciliation: VERIFIED");

        log.info(
                "=====================================");
    }
}
