
CREATE OR REPLACE FUNCTION protect_issued_loan_offer()
RETURNS TRIGGER AS $$
BEGIN
    -- Once an offer leaves DRAFT, financial terms
    -- and its version must never be changed.

    IF OLD.status <> 'DRAFT' THEN

        IF NEW.application_id IS DISTINCT FROM OLD.application_id
           OR NEW.version IS DISTINCT FROM OLD.version
           OR NEW.principal_amount IS DISTINCT FROM OLD.principal_amount
           OR NEW.annual_interest_rate IS DISTINCT FROM OLD.annual_interest_rate
           OR NEW.tenure_months IS DISTINCT FROM OLD.tenure_months
           OR NEW.total_interest IS DISTINCT FROM OLD.total_interest
           OR NEW.total_repayment IS DISTINCT FROM OLD.total_repayment
           OR NEW.created_at IS DISTINCT FROM OLD.created_at
        THEN
            RAISE EXCEPTION
                'Issued loan offer terms cannot be modified';
        END IF;

    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_protect_issued_loan_offer
BEFORE UPDATE ON loan_offers
FOR EACH ROW
EXECUTE FUNCTION protect_issued_loan_offer();
