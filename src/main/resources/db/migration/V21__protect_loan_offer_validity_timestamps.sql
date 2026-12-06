
-- V21: Protect loan offer validity timestamps.
--
-- Objectives:
-- 1. Require validity timestamps for new issuances.
-- 2. Prevent changes to assigned validity timestamps.
-- 3. Preserve historical NULL expiration deadlines.
-- 4. Preserve existing financial and lifecycle protections.


-- ==========================================
-- VALIDITY TIMESTAMP PROTECTION FUNCTION
-- ==========================================

CREATE FUNCTION protect_loan_offer_validity_timestamps()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN

    -- ======================================
    -- NEW OFFER CREATION
    -- ======================================

    IF TG_OP = 'INSERT' THEN

        IF NEW.issued_at IS NOT NULL
           OR NEW.expires_at IS NOT NULL THEN

            RAISE EXCEPTION
                'New loan offers cannot have validity timestamps'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;


    -- ======================================
    -- DRAFT TO ISSUED TRANSITION
    -- ======================================

    IF OLD.status = 'DRAFT'
       AND NEW.status = 'ISSUED' THEN

        IF OLD.issued_at IS NOT NULL
           OR OLD.expires_at IS NOT NULL THEN

            RAISE EXCEPTION
                'Draft loan offer already has validity timestamps'
                USING ERRCODE = '23514';

        END IF;


        -- Both timestamps are mandatory for
        -- every new issuance.

        IF NEW.issued_at IS NULL
           OR NEW.expires_at IS NULL THEN

            RAISE EXCEPTION
                'Loan offer issuance requires both validity timestamps'
                USING ERRCODE = '23514';

        END IF;


        -- Issuance cannot precede creation.

        IF NEW.issued_at < NEW.created_at THEN

            RAISE EXCEPTION
                'Loan offer issuance cannot precede creation'
                USING ERRCODE = '23514';

        END IF;


        -- Expiration must follow issuance.

        IF NEW.expires_at <= NEW.issued_at THEN

            RAISE EXCEPTION
                'Loan offer expiration must be after issuance'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;


    -- ======================================
    -- VALIDITY TIMESTAMP IMMUTABILITY
    -- ======================================

    -- Outside the DRAFT -> ISSUED transition,
    -- validity timestamps must never change.
    --
    -- IS DISTINCT FROM provides NULL-safe
    -- comparisons for historical records.

    IF NEW.issued_at IS DISTINCT FROM OLD.issued_at
       OR NEW.expires_at IS DISTINCT FROM OLD.expires_at THEN

        RAISE EXCEPTION
            'Loan offer validity timestamps cannot be modified'
            USING ERRCODE = '23514';

    END IF;


    -- ======================================
    -- DRAFT TIMESTAMP PROTECTION
    -- ======================================

    IF NEW.status = 'DRAFT'
       AND (
           NEW.issued_at IS NOT NULL
           OR NEW.expires_at IS NOT NULL
       ) THEN

        RAISE EXCEPTION
            'Draft loan offers cannot have validity timestamps'
            USING ERRCODE = '23514';

    END IF;


    RETURN NEW;

END;
$$;


-- ==========================================
-- REGISTER DATABASE TRIGGER
-- ==========================================

-- PostgreSQL executes triggers of the same
-- kind in alphabetical order.
--
-- The "trg_zz_" prefix ensures this trigger
-- executes after existing financial and
-- repayment schedule validation triggers.

CREATE TRIGGER trg_zz_protect_loan_offer_validity_timestamps
BEFORE INSERT OR UPDATE
ON loan_offers
FOR EACH ROW
EXECUTE FUNCTION protect_loan_offer_validity_timestamps();
