
-- V14: Enforce contractual installment boundaries.

CREATE OR REPLACE FUNCTION
    validate_repayment_installment_boundaries()

RETURNS TRIGGER
LANGUAGE plpgsql

AS $$

DECLARE

    contractual_tenure INTEGER;

    contractual_principal NUMERIC(15, 2);

BEGIN

    -- Retrieve and lock the associated loan offer.

    SELECT
        tenure_months,
        principal_amount

    INTO
        contractual_tenure,
        contractual_principal

    FROM loan_offers

    WHERE id = NEW.offer_id

    FOR UPDATE;


    -- Reject installments for nonexistent offers.

    IF NOT FOUND THEN

        RAISE EXCEPTION
            'Referenced loan offer does not exist'

            USING ERRCODE = '23503';

    END IF;


    -- Installment numbers must remain within tenure.

    IF NEW.installment_number < 1

        OR NEW.installment_number > contractual_tenure

    THEN

        RAISE EXCEPTION
            'Installment number % exceeds contractual tenure of % months',
            NEW.installment_number,
            contractual_tenure

            USING ERRCODE = '23514';

    END IF;


    -- The opening balance must not exceed
    -- the original contractual principal.

    IF NEW.opening_balance > contractual_principal THEN

        RAISE EXCEPTION
            'Opening balance exceeds contractual principal'

            USING ERRCODE = '23514';

    END IF;


    -- The first installment must begin with
    -- the original contractual principal.

    IF NEW.installment_number = 1

        AND NEW.opening_balance <> contractual_principal

    THEN

        RAISE EXCEPTION
            'First installment opening balance must equal contractual principal'

            USING ERRCODE = '23514';

    END IF;


    -- The final installment must fully settle
    -- the contractual principal balance.

    IF NEW.installment_number = contractual_tenure

        AND NEW.closing_balance <> 0

    THEN

        RAISE EXCEPTION
            'Final installment closing balance must be zero'

            USING ERRCODE = '23514';

    END IF;


    -- Non-final installments must retain
    -- a positive outstanding balance.

    IF NEW.installment_number < contractual_tenure

        AND NEW.closing_balance <= 0

    THEN

        RAISE EXCEPTION
            'Non-final installment must retain a positive closing balance'

            USING ERRCODE = '23514';

    END IF;


    RETURN NEW;

END;

$$;


-- Validate every newly inserted repayment installment.

CREATE TRIGGER trg_repayment_installment_boundaries

BEFORE INSERT

ON loan_offer_repayment_schedule

FOR EACH ROW

EXECUTE FUNCTION
    validate_repayment_installment_boundaries();
