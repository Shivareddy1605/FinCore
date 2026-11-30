
CREATE OR REPLACE FUNCTION protect_issued_loan_offer()
RETURNS TRIGGER AS $$
BEGIN

    -- Protect financial terms during issuance
    -- and after an offer has left DRAFT.
    IF OLD.status <> 'DRAFT'
       OR NEW.status <> 'DRAFT' THEN

        IF NEW.application_id
                IS DISTINCT FROM OLD.application_id
           OR NEW.version
                IS DISTINCT FROM OLD.version
           OR NEW.principal_amount
                IS DISTINCT FROM OLD.principal_amount
           OR NEW.annual_interest_rate
                IS DISTINCT FROM OLD.annual_interest_rate
           OR NEW.tenure_months
                IS DISTINCT FROM OLD.tenure_months
           OR NEW.total_interest
                IS DISTINCT FROM OLD.total_interest
           OR NEW.total_repayment
                IS DISTINCT FROM OLD.total_repayment
           OR NEW.created_at
                IS DISTINCT FROM OLD.created_at
        THEN
            RAISE EXCEPTION
                'Issued loan offer terms cannot be modified';
        END IF;

    END IF;

    -- Restrict permitted lifecycle transitions.
    IF NEW.status IS DISTINCT FROM OLD.status THEN

        IF NOT (
            (OLD.status = 'DRAFT'
                AND NEW.status IN ('ISSUED', 'WITHDRAWN'))

            OR

            (OLD.status = 'ISSUED'
                AND NEW.status IN (
                    'ACCEPTED',
                    'EXPIRED',
                    'WITHDRAWN'
                ))
        ) THEN

            RAISE EXCEPTION
                'Invalid loan offer status transition';

        END IF;

    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;


-- Prevent deletion of offers that have
-- already left the DRAFT state.

CREATE OR REPLACE FUNCTION prevent_issued_offer_deletion()
RETURNS TRIGGER AS $$
BEGIN

    IF OLD.status <> 'DRAFT' THEN
        RAISE EXCEPTION
            'Issued loan offers cannot be deleted';
    END IF;

    RETURN OLD;
END;
$$ LANGUAGE plpgsql;


CREATE TRIGGER trg_prevent_issued_offer_deletion
BEFORE DELETE ON loan_offers
FOR EACH ROW
EXECUTE FUNCTION prevent_issued_offer_deletion();
