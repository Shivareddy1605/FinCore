
-- V16: Enforce complete repayment schedule financial integrity.
--
-- Validate aggregate financial terms when the schedule
-- reaches its contractual installment count.
--
-- Incomplete historical draft schedules remain supported
-- until lifecycle-level completeness enforcement.


CREATE OR REPLACE FUNCTION
    validate_complete_repayment_schedule()

RETURNS TRIGGER
LANGUAGE plpgsql

AS $$

DECLARE

    contractual_tenure INTEGER;

    contractual_principal NUMERIC(15, 2);

    contractual_interest NUMERIC(15, 2);

    contractual_repayment NUMERIC(15, 2);

    actual_count BIGINT;

    minimum_installment INTEGER;

    maximum_installment INTEGER;

    actual_principal NUMERIC;

    actual_interest NUMERIC;

    actual_repayment NUMERIC;

    initial_opening_balance NUMERIC;

    final_closing_balance NUMERIC;

BEGIN

    -- Retrieve contractual financial terms.

    SELECT
        tenure_months,
        principal_amount,
        total_interest,
        total_repayment

    INTO
        contractual_tenure,
        contractual_principal,
        contractual_interest,
        contractual_repayment

    FROM loan_offers

    WHERE id = NEW.offer_id

    FOR UPDATE;


    IF NOT FOUND THEN

        RAISE EXCEPTION
            'Referenced loan offer does not exist'

            USING ERRCODE = '23503';

    END IF;


    -- Calculate persisted schedule totals.

    SELECT
        COUNT(*),
        MIN(installment_number),
        MAX(installment_number),
        COALESCE(SUM(principal_amount), 0),
        COALESCE(SUM(interest_amount), 0),
        COALESCE(SUM(installment_amount), 0)

    INTO
        actual_count,
        minimum_installment,
        maximum_installment,
        actual_principal,
        actual_interest,
        actual_repayment

    FROM loan_offer_repayment_schedule

    WHERE offer_id = NEW.offer_id;


    -- Reject excessive schedules.

    IF actual_count > contractual_tenure THEN

        RAISE EXCEPTION
            'Repayment schedule exceeds contractual tenure'

            USING ERRCODE = '23514';

    END IF;


    -- Allow temporary incomplete draft schedules.

    IF actual_count < contractual_tenure THEN

        RETURN NEW;

    END IF;


    -- Validate complete installment numbering.

    IF minimum_installment <> 1

        OR maximum_installment <> contractual_tenure

    THEN

        RAISE EXCEPTION
            'Repayment schedule installment sequence is incomplete'

            USING ERRCODE = '23514';

    END IF;


    -- Validate total principal.

    IF actual_principal <> contractual_principal THEN

        RAISE EXCEPTION

            'Repayment schedule principal mismatch: expected %, actual %',

            contractual_principal,
            actual_principal

            USING ERRCODE = '23514';

    END IF;


    -- Validate total interest.

    IF actual_interest <> contractual_interest THEN

        RAISE EXCEPTION

            'Repayment schedule interest mismatch: expected %, actual %',

            contractual_interest,
            actual_interest

            USING ERRCODE = '23514';

    END IF;


    -- Validate total repayment.

    IF actual_repayment <> contractual_repayment THEN

        RAISE EXCEPTION

            'Repayment schedule total repayment mismatch: expected %, actual %',

            contractual_repayment,
            actual_repayment

            USING ERRCODE = '23514';

    END IF;


    -- Validate the first installment opening balance.

    SELECT opening_balance

    INTO initial_opening_balance

    FROM loan_offer_repayment_schedule

    WHERE offer_id = NEW.offer_id

      AND installment_number = 1;


    IF initial_opening_balance
        IS DISTINCT FROM contractual_principal THEN

        RAISE EXCEPTION
            'Repayment schedule initial balance mismatch'

            USING ERRCODE = '23514';

    END IF;


    -- Validate the final installment closing balance.

    SELECT closing_balance

    INTO final_closing_balance

    FROM loan_offer_repayment_schedule

    WHERE offer_id = NEW.offer_id

      AND installment_number = contractual_tenure;


    IF final_closing_balance IS DISTINCT FROM 0 THEN

        RAISE EXCEPTION
            'Repayment schedule final balance must be zero'

            USING ERRCODE = '23514';

    END IF;


    -- Verify continuity across the complete schedule.

    IF EXISTS (

        SELECT 1

        FROM loan_offer_repayment_schedule current_row

        JOIN loan_offer_repayment_schedule next_row

          ON next_row.offer_id = current_row.offer_id

         AND next_row.installment_number =
             current_row.installment_number + 1

        WHERE current_row.offer_id = NEW.offer_id

          AND current_row.closing_balance
              <> next_row.opening_balance

    ) THEN

        RAISE EXCEPTION
            'Repayment schedule contains balance discontinuity'

            USING ERRCODE = '23514';

    END IF;


    RETURN NEW;

END;

$$;


CREATE TRIGGER trg_complete_repayment_schedule_integrity

AFTER INSERT

ON loan_offer_repayment_schedule

FOR EACH ROW

EXECUTE FUNCTION
    validate_complete_repayment_schedule();
