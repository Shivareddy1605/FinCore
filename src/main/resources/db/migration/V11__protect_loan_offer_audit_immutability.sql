
-- Prevent modification or removal of loan offer audit records.

CREATE OR REPLACE FUNCTION prevent_loan_offer_audit_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN

    RAISE EXCEPTION
        'Loan offer audit records are immutable. Operation % is not permitted.',
        TG_OP
        USING ERRCODE = '55000';

END;
$$;


-- Prevent UPDATE and DELETE operations.

CREATE TRIGGER trg_loan_offer_audit_immutable
BEFORE UPDATE OR DELETE
ON loan_offer_audit
FOR EACH ROW
EXECUTE FUNCTION prevent_loan_offer_audit_mutation();


-- Prevent removal of audit history through TRUNCATE.

CREATE TRIGGER trg_loan_offer_audit_no_truncate
BEFORE TRUNCATE
ON loan_offer_audit
FOR EACH STATEMENT
EXECUTE FUNCTION prevent_loan_offer_audit_mutation();
