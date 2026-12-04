
-- V15: Enforce cross-installment balance continuity.
--
-- Validate both preceding and succeeding installments
-- to support safe insertion in either order.


CREATE OR REPLACE FUNCTION
    validate_repayment_balance_continuity()

RETURNS TRIGGER
LANGUAGE plpgsql

AS $$

DECLARE

    previous_closing_balance NUMERIC(15, 2);

    next_opening_balance NUMERIC(15, 2);

BEGIN

    -- Serialize schedule insertions for the same offer.

    PERFORM id

    FROM loan_offers

    WHERE id = NEW.offer_id

    FOR UPDATE;


    IF NOT FOUND THEN

        RAISE EXCEPTION
            'Referenced loan offer does not exist'

            USING ERRCODE = '23503';

    END IF;


    -- Validate continuity with the previous installment,
    -- if that installment already exists.

    IF NEW.installment_number > 1 THEN

        SELECT closing_balance

        INTO previous_closing_balance

        FROM loan_offer_repayment_schedule

        WHERE offer_id = NEW.offer_id

          AND installment_number =
              NEW.installment_number - 1;


        IF FOUND THEN

            IF NEW.opening_balance
                <> previous_closing_balance THEN

                RAISE EXCEPTION

                    'Installment % opening balance % does not match previous installment closing balance %',

                    NEW.installment_number,

                    NEW.opening_balance,

                    previous_closing_balance

                    USING ERRCODE = '23514';

            END IF;

        END IF;

    END IF;


    -- Validate continuity with the next installment,
    -- if that installment already exists.

    SELECT opening_balance

    INTO next_opening_balance

    FROM loan_offer_repayment_schedule

    WHERE offer_id = NEW.offer_id

      AND installment_number =
          NEW.installment_number + 1;


    IF FOUND THEN

        IF NEW.closing_balance
            <> next_opening_balance THEN

            RAISE EXCEPTION

                'Installment % closing balance % does not match next installment opening balance %',

                NEW.installment_number,

                NEW.closing_balance,

                next_opening_balance

                USING ERRCODE = '23514';

        END IF;

    END IF;


    RETURN NEW;

END;

$$;


CREATE TRIGGER trg_repayment_balance_continuity

BEFORE INSERT

ON loan_offer_repayment_schedule

FOR EACH ROW

EXECUTE FUNCTION
    validate_repayment_balance_continuity();
