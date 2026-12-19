-- Demo-only servicing records. No funds are transferred by this module.
CREATE TABLE loan_demo_disbursements (
    offer_id UUID PRIMARY KEY REFERENCES loan_offers(id),
    amount NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    recorded_by UUID NOT NULL REFERENCES user_accounts(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE loan_demo_installment_payments (
    offer_id UUID NOT NULL REFERENCES loan_demo_disbursements(offer_id),
    installment_number INTEGER NOT NULL,
    amount NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    recorded_by UUID NOT NULL REFERENCES user_accounts(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (offer_id, installment_number),
    FOREIGN KEY (offer_id, installment_number)
        REFERENCES loan_offer_repayment_schedule(offer_id, installment_number)
);

CREATE FUNCTION validate_demo_servicing_entry()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    contract_amount NUMERIC(15,2);
    contract_status VARCHAR;
BEGIN
    -- Serialize writes for this contract, including concurrent direct inserts.
    SELECT principal_amount, status INTO contract_amount, contract_status
    FROM loan_offers WHERE id = NEW.offer_id FOR UPDATE;

    IF NOT FOUND OR contract_status <> 'ACCEPTED' THEN
        RAISE EXCEPTION 'Demo servicing requires an accepted offer'
            USING ERRCODE = '23514';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM user_accounts
        WHERE id = NEW.recorded_by AND status = 'ACTIVE'
          AND role IN ('OPERATIONS', 'ADMIN')
    ) THEN
        RAISE EXCEPTION 'Demo servicing requires active staff'
            USING ERRCODE = '23514';
    END IF;

    IF TG_TABLE_NAME = 'loan_demo_installment_payments' THEN
        IF NOT EXISTS (
            SELECT 1 FROM loan_demo_disbursements WHERE offer_id = NEW.offer_id
        ) THEN
            RAISE EXCEPTION 'Demo disbursement must be recorded first'
                USING ERRCODE = '23514';
        END IF;

        SELECT installment_amount INTO contract_amount
        FROM loan_offer_repayment_schedule
        WHERE offer_id = NEW.offer_id AND installment_number = NEW.installment_number;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'Installment not found'
                USING ERRCODE = '23514';
        END IF;

        IF EXISTS (
            SELECT 1 FROM loan_offer_repayment_schedule s
            WHERE s.offer_id = NEW.offer_id
              AND s.installment_number < NEW.installment_number
              AND NOT EXISTS (
                  SELECT 1 FROM loan_demo_installment_payments p
                  WHERE p.offer_id = s.offer_id
                    AND p.installment_number = s.installment_number
              )
        ) THEN
            RAISE EXCEPTION 'Previous installments must be recorded first'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.amount IS DISTINCT FROM contract_amount THEN
        RAISE EXCEPTION 'Recorded amount must match the immutable contract'
            USING ERRCODE = '23514';
    END IF;

    NEW.recorded_at := clock_timestamp();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_validate_demo_disbursement
BEFORE INSERT ON loan_demo_disbursements
FOR EACH ROW EXECUTE FUNCTION validate_demo_servicing_entry();

CREATE TRIGGER trg_validate_demo_payment
BEFORE INSERT ON loan_demo_installment_payments
FOR EACH ROW EXECUTE FUNCTION validate_demo_servicing_entry();

CREATE FUNCTION protect_demo_servicing_entry()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Demo servicing entries are immutable'
        USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_protect_demo_disbursement
BEFORE UPDATE OR DELETE ON loan_demo_disbursements
FOR EACH ROW EXECUTE FUNCTION protect_demo_servicing_entry();

CREATE TRIGGER trg_protect_demo_payment
BEFORE UPDATE OR DELETE ON loan_demo_installment_payments
FOR EACH ROW EXECUTE FUNCTION protect_demo_servicing_entry();
