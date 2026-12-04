
-- Protect persisted repayment schedule records
-- against unauthorized modification and deletion.

CREATE OR REPLACE FUNCTION
    prevent_repayment_schedule_mutation()

RETURNS TRIGGER
LANGUAGE plpgsql

AS $$

BEGIN

    RAISE EXCEPTION
        'Loan offer repayment schedule records are immutable. Operation % is not permitted.',
        TG_OP

        USING ERRCODE = '55000';

END;

$$;


-- Prevent updates and deletions of existing installments.

CREATE TRIGGER trg_repayment_schedule_immutable

BEFORE UPDATE OR DELETE

ON loan_offer_repayment_schedule

FOR EACH ROW

EXECUTE FUNCTION
    prevent_repayment_schedule_mutation();


-- Prevent truncation of the repayment schedule table.

CREATE TRIGGER trg_repayment_schedule_no_truncate

BEFORE TRUNCATE

ON loan_offer_repayment_schedule

FOR EACH STATEMENT

EXECUTE FUNCTION
    prevent_repayment_schedule_mutation();

