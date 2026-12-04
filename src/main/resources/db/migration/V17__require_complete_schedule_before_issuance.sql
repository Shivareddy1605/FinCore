
-- V17: Protect the relationship between loan offer
-- lifecycle transitions and repayment schedules.


CREATE OR REPLACE FUNCTION
    enforce_loan_offer_schedule_integrity()

RETURNS TRIGGER
LANGUAGE plpgsql

AS $$

DECLARE

    installment_count BIGINT;

    minimum_installment INTEGER;

    maximum_installment INTEGER;

    schedule_principal NUMERIC;

    schedule_interest NUMERIC;

    schedule_repayment NUMERIC;

    initial_balance NUMERIC;

    final_balance NUMERIC;

BEGIN

    -- 1. Every newly created offer must begin as DRAFT.

    IF TG_OP = 'INSERT' THEN

        IF NEW.status IS DISTINCT FROM 'DRAFT' THEN

            RAISE EXCEPTION
                'New loan offers must begin in DRAFT status'

                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;


    -- 2. Protect contractual terms once repayment
    -- schedule records have been created.
    --
    -- Existing V9 protection remains responsible
    -- for changes during and after issuance.

    IF OLD.status = 'DRAFT'

        AND NEW.status = 'DRAFT'

        AND EXISTS (

            SELECT 1

            FROM loan_offer_repayment_schedule

            WHERE offer_id = OLD.id

        )

    THEN

        IF NEW.id
                IS DISTINCT FROM OLD.id

           OR NEW.application_id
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

                'Loan offer terms cannot be modified after repayment schedule creation'

                USING ERRCODE = '23514';

        END IF;

    END IF;


    -- 3. Require complete repayment schedules
    -- before issuance or acceptance.

    IF NEW.status IN ('ISSUED', 'ACCEPTED') THEN


        SELECT

            COUNT(*),

            MIN(installment_number),

            MAX(installment_number),

            COALESCE(SUM(principal_amount), 0),

            COALESCE(SUM(interest_amount), 0),

            COALESCE(SUM(installment_amount), 0)

        INTO

            installment_count,

            minimum_installment,

            maximum_installment,

            schedule_principal,

            schedule_interest,

            schedule_repayment

        FROM loan_offer_repayment_schedule

        WHERE offer_id = NEW.id;


        -- Verify mandatory schedule completeness.

        IF installment_count <> NEW.tenure_months THEN

            RAISE EXCEPTION

                'Loan offer requires a complete repayment schedule: expected % installments, found %',

                NEW.tenure_months,

                installment_count

                USING ERRCODE = '23514';

        END IF;


        -- Verify contractual installment numbering.

        IF minimum_installment IS DISTINCT FROM 1

           OR maximum_installment
                IS DISTINCT FROM NEW.tenure_months

        THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule has invalid installment numbering'

                USING ERRCODE = '23514';

        END IF;


        -- Verify aggregate financial reconciliation.

        IF schedule_principal
                IS DISTINCT FROM NEW.principal_amount

           OR schedule_interest
                IS DISTINCT FROM NEW.total_interest

           OR schedule_repayment
                IS DISTINCT FROM NEW.total_repayment

        THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule financial reconciliation failed'

                USING ERRCODE = '23514';

        END IF;


        -- Verify initial opening balance.

        SELECT opening_balance

        INTO initial_balance

        FROM loan_offer_repayment_schedule

        WHERE offer_id = NEW.id

          AND installment_number = 1;


        IF initial_balance
                IS DISTINCT FROM NEW.principal_amount

        THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule initial balance mismatch'

                USING ERRCODE = '23514';

        END IF;


        -- Verify final closing balance.

        SELECT closing_balance

        INTO final_balance

        FROM loan_offer_repayment_schedule

        WHERE offer_id = NEW.id

          AND installment_number = NEW.tenure_months;


        IF final_balance IS DISTINCT FROM 0 THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule final balance must be zero'

                USING ERRCODE = '23514';

        END IF;


        -- Verify cross-installment balance continuity.

        IF EXISTS (

            SELECT 1

            FROM loan_offer_repayment_schedule current_row

            JOIN loan_offer_repayment_schedule next_row

              ON next_row.offer_id = current_row.offer_id

             AND next_row.installment_number =
                 current_row.installment_number + 1

            WHERE current_row.offer_id = NEW.id

              AND current_row.closing_balance
                    <> next_row.opening_balance

        ) THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule contains balance discontinuity'

                USING ERRCODE = '23514';

        END IF;


        -- Verify individual installment boundaries,
        -- including records created before V14.

        IF EXISTS (

            SELECT 1

            FROM loan_offer_repayment_schedule

            WHERE offer_id = NEW.id

              AND (

                  installment_number < 1

                  OR installment_number > NEW.tenure_months

                  OR opening_balance > NEW.principal_amount

                  OR (

                      installment_number < NEW.tenure_months

                      AND closing_balance <= 0

                  )

              )

        ) THEN

            RAISE EXCEPTION

                'Loan offer repayment schedule contains invalid installment boundaries'

                USING ERRCODE = '23514';

        END IF;

    END IF;


    RETURN NEW;

END;

$$;


-- PostgreSQL executes triggers of the same type
-- in alphabetical order.
--
-- The "validate" prefix places this trigger after
-- the existing V9 trg_protect_issued_loan_offer trigger,
-- preserving the original lifecycle error messages.


CREATE TRIGGER trg_validate_loan_offer_schedule_integrity

BEFORE INSERT OR UPDATE

ON loan_offers

FOR EACH ROW

EXECUTE FUNCTION
    enforce_loan_offer_schedule_integrity();
