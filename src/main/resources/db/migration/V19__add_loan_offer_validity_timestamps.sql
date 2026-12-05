
-- V19: Introduce loan offer validity timestamps.
--
-- Historical issuance timestamps are reconstructed
-- from immutable issuance audit records.
--
-- Historical expiration deadlines remain NULL
-- because no previous validity policy existed.

ALTER TABLE loan_offers
    ADD COLUMN issued_at TIMESTAMPTZ,
    ADD COLUMN expires_at TIMESTAMPTZ;


-- ==========================================
-- VALIDATE HISTORICAL AUDIT INTEGRITY
-- ==========================================

DO $$
BEGIN

    IF EXISTS (
        SELECT offer_id
        FROM loan_offer_audit
        WHERE action = 'ISSUED'
        GROUP BY offer_id
        HAVING COUNT(*) > 1
    ) THEN

        RAISE EXCEPTION
            'V19 migration aborted: duplicate issuance audits detected';

    END IF;


    IF EXISTS (
        SELECT 1
        FROM loan_offers lo
        WHERE lo.status IN (
            'ISSUED',
            'ACCEPTED',
            'EXPIRED'
        )
        AND NOT EXISTS (
            SELECT 1
            FROM loan_offer_audit loa
            WHERE loa.offer_id = lo.id
              AND loa.action = 'ISSUED'
        )
    ) THEN

        RAISE EXCEPTION
            'V19 migration aborted: missing historical issuance audit';

    END IF;


    IF EXISTS (
        SELECT 1
        FROM loan_offers lo
        JOIN loan_offer_audit loa
            ON loa.offer_id = lo.id
        WHERE loa.action = 'ISSUED'
          AND loa.performed_at < lo.created_at
    ) THEN

        RAISE EXCEPTION
            'V19 migration aborted: invalid issuance chronology';

    END IF;


    IF EXISTS (
        SELECT 1
        FROM loan_offer_audit issued
        JOIN loan_offer_audit accepted
            ON accepted.offer_id = issued.offer_id
        WHERE issued.action = 'ISSUED'
          AND accepted.action = 'ACCEPTED'
          AND accepted.performed_at < issued.performed_at
    ) THEN

        RAISE EXCEPTION
            'V19 migration aborted: invalid acceptance chronology';

    END IF;


    IF EXISTS (
        SELECT 1
        FROM loan_offers lo
        JOIN loan_offer_audit loa
            ON loa.offer_id = lo.id
        WHERE lo.status = 'DRAFT'
          AND loa.action = 'ISSUED'
    ) THEN

        RAISE EXCEPTION
            'V19 migration aborted: draft has an issuance audit';

    END IF;

END;
$$;


-- ==========================================
-- RECONSTRUCT HISTORICAL ISSUANCE TIMESTAMPS
-- ==========================================

UPDATE loan_offers lo
SET issued_at = loa.performed_at
FROM loan_offer_audit loa
WHERE loa.offer_id = lo.id
  AND loa.action = 'ISSUED'
  AND lo.status <> 'DRAFT';


-- ==========================================
-- TIMESTAMP INTEGRITY CONSTRAINTS
-- ==========================================

ALTER TABLE loan_offers
    ADD CONSTRAINT chk_loan_offer_issuance_chronology
    CHECK (
        issued_at IS NULL
        OR issued_at >= created_at
    );


ALTER TABLE loan_offers
    ADD CONSTRAINT chk_loan_offer_expiration_chronology
    CHECK (
        expires_at IS NULL
        OR (
            issued_at IS NOT NULL
            AND expires_at > issued_at
        )
    );


ALTER TABLE loan_offers
    ADD CONSTRAINT chk_loan_offer_draft_validity
    CHECK (
        status <> 'DRAFT'
        OR (
            issued_at IS NULL
            AND expires_at IS NULL
        )
    );


-- ==========================================
-- INDEX FOR FUTURE EXPIRATION PROCESSING
-- ==========================================

CREATE INDEX idx_loan_offers_pending_expiration
    ON loan_offers (expires_at)
    WHERE status = 'ISSUED'
      AND expires_at IS NOT NULL;
