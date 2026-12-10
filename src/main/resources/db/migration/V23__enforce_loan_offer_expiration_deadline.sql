
-- V23: Enforce loan offer expiration deadlines.
--
-- Prevent premature expiration of issued offers
-- independently of Java service validation.
--
-- Historical offers without expiration deadlines
-- cannot be expired until an explicit policy
-- for historical offers is established.


-- ==========================================
-- EXPIRATION DEADLINE PROTECTION FUNCTION
-- ==========================================

CREATE FUNCTION enforce_loan_offer_expiration_deadline()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN

    -- Apply deadline enforcement only when
    -- an issued offer transitions to EXPIRED.

    IF OLD.status = 'ISSUED'
       AND NEW.status = 'EXPIRED' THEN

        -- Historical offers without a known
        -- deadline must not be expired.

        IF OLD.expires_at IS NULL THEN

            RAISE EXCEPTION
                'Loan offer has no expiration deadline'
                USING
                    ERRCODE = '23514',
                    CONSTRAINT =
                        'chk_loan_offer_expiration_deadline_required';

        END IF;


        -- Use the actual PostgreSQL wall clock.
        --
        -- Expiration is permitted at or after
        -- the original contractual deadline.

        IF clock_timestamp() < OLD.expires_at THEN

            RAISE EXCEPTION
                'Loan offer expiration deadline has not been reached'
                USING
                    ERRCODE = '23514',
                    CONSTRAINT =
                        'chk_loan_offer_expiration_deadline';

        END IF;

    END IF;


    RETURN NEW;

END;
$$;


-- ==========================================
-- REGISTER EXPIRATION DEADLINE TRIGGER
-- ==========================================

-- Execute after existing financial, schedule
-- and validity timestamp protection triggers.

CREATE TRIGGER trg_zzz_enforce_loan_offer_expiration_deadline
BEFORE UPDATE
ON loan_offers
FOR EACH ROW
EXECUTE FUNCTION enforce_loan_offer_expiration_deadline();
