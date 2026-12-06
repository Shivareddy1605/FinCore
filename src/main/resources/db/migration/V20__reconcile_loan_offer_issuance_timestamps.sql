
-- V20: Reconcile missing loan offer issuance timestamps.
--
-- Recover historical issuance timestamps from immutable
-- audit records without modifying existing validity deadlines.

-- ==========================================
-- VALIDATE HISTORICAL AUDIT INTEGRITY
-- ==========================================

DO $$
BEGIN

    IF EXISTS (
        SELECT lo.id
        FROM loan_offers lo
        LEFT JOIN loan_offer_audit loa
            ON loa.offer_id = lo.id
            AND loa.action = 'ISSUED'
        WHERE lo.issued_at IS NULL
          AND (
              lo.status IN ('ISSUED', 'ACCEPTED', 'EXPIRED')
              OR (
                  lo.status = 'WITHDRAWN'
                  AND EXISTS (
                      SELECT 1
                      FROM loan_offer_audit audit
                      WHERE audit.offer_id = lo.id
                        AND audit.action = 'ISSUED'
                  )
              )
          )
        GROUP BY lo.id, lo.created_at
        HAVING COUNT(loa.id) <> 1
            OR MIN(loa.performed_at) IS NULL
            OR MIN(loa.performed_at) < lo.created_at
    ) THEN

        RAISE EXCEPTION
            'V20 reconciliation aborted: invalid historical issuance audit';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM loan_offers lo
        JOIN loan_offer_audit issued
            ON issued.offer_id = lo.id
            AND issued.action = 'ISSUED'
        JOIN loan_offer_audit accepted
            ON accepted.offer_id = lo.id
            AND accepted.action = 'ACCEPTED'
        WHERE lo.issued_at IS NULL
          AND accepted.performed_at < issued.performed_at
    ) THEN

        RAISE EXCEPTION
            'V20 reconciliation aborted: invalid acceptance chronology';

    END IF;

END;
$$;


-- ==========================================
-- RECOVER MISSING ISSUANCE TIMESTAMPS
-- ==========================================

DO $$
DECLARE
    reconciled_count BIGINT;
BEGIN

    UPDATE loan_offers lo
    SET issued_at = loa.performed_at
    FROM loan_offer_audit loa
    WHERE loa.offer_id = lo.id
      AND loa.action = 'ISSUED'
      AND lo.issued_at IS NULL
      AND lo.status IN (
          'ISSUED',
          'ACCEPTED',
          'EXPIRED',
          'WITHDRAWN'
      );

    GET DIAGNOSTICS reconciled_count = ROW_COUNT;

    RAISE NOTICE
        'V20 reconciliation completed: % issuance timestamps recovered',
        reconciled_count;

END;
$$;


-- ==========================================
-- VERIFY RECONCILIATION COMPLETENESS
-- ==========================================

DO $$
BEGIN

    IF EXISTS (
        SELECT 1
        FROM loan_offers
        WHERE status IN ('ISSUED', 'ACCEPTED', 'EXPIRED')
          AND issued_at IS NULL
    ) THEN

        RAISE EXCEPTION
            'V20 reconciliation incomplete: missing issuance timestamps';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM loan_offers
        WHERE status = 'DRAFT'
          AND (
              issued_at IS NOT NULL
              OR expires_at IS NOT NULL
          )
    ) THEN

        RAISE EXCEPTION
            'V20 reconciliation failed: invalid draft timestamps';

    END IF;

END;
$$;
