
-- V22: Enforce loan offer acceptance deadlines.
--
-- Prevent acceptance of expired offers at the
-- database level, independently of the Java service.
--
-- Historical NULL deadlines remain unchanged.


-- ==========================================
-- ACCEPTANCE DEADLINE PROTECTION FUNCTION
-- ==========================================

CREATE FUNCTION enforce_loan_offer_acceptance_deadline()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN

    -- Apply deadline enforcement only when
    -- an issued offer transitions to ACCEPTED.

    IF OLD.status = 'ISSUED'
       AND NEW.status = 'ACCEPTED' THEN

        -- Historical offers without a known
        -- expiration deadline retain compatibility.

        IF OLD.expires_at IS NULL THEN

            RETURN NEW;

        END IF;


        -- Use the actual PostgreSQL wall clock.
        --
        -- Do not use now() or CURRENT_TIMESTAMP,
        -- because those represent transaction
        -- start time rather than the actual time.

        IF clock_timestamp() >= OLD.expires_at THEN

            RAISE EXCEPTION
                'Loan offer acceptance deadline has expired'
                USING
                    ERRCODE = '23514',
                    CONSTRAINT = 'chk_loan_offer_acceptance_deadline';

        END IF;

    END IF;


    RETURN NEW;

END;
$$;


-- ==========================================
-- REGISTER ACCEPTANCE DEADLINE TRIGGER
-- ==========================================

-- Execute after existing financial, schedule
-- and validity timestamp protection triggers.

CREATE TRIGGER trg_zzz_enforce_loan_offer_acceptance_deadline
BEFORE UPDATE
ON loan_offers
FOR EACH ROW
EXECUTE FUNCTION enforce_loan_offer_acceptance_deadline();
