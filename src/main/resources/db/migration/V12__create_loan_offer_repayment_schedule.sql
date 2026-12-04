
CREATE TABLE loan_offer_repayment_schedule (

    id UUID PRIMARY KEY,

    offer_id UUID NOT NULL,

    installment_number INTEGER NOT NULL,

    opening_balance NUMERIC(15, 2) NOT NULL,

    installment_amount NUMERIC(15, 2) NOT NULL,

    principal_amount NUMERIC(15, 2) NOT NULL,

    interest_amount NUMERIC(15, 2) NOT NULL,

    closing_balance NUMERIC(15, 2) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_repayment_schedule_offer
        FOREIGN KEY (offer_id)
        REFERENCES loan_offers(id),

    CONSTRAINT uq_offer_installment_number
        UNIQUE (offer_id, installment_number),

    CONSTRAINT chk_installment_number
        CHECK (
            installment_number BETWEEN 1 AND 120
        ),

    CONSTRAINT chk_opening_balance
        CHECK (opening_balance > 0),

    CONSTRAINT chk_installment_amount
        CHECK (installment_amount > 0),

    CONSTRAINT chk_installment_principal
        CHECK (principal_amount > 0),

    CONSTRAINT chk_installment_interest
        CHECK (interest_amount >= 0),

    CONSTRAINT chk_closing_balance
        CHECK (closing_balance >= 0),

    CONSTRAINT chk_installment_components
        CHECK (
            installment_amount =
                principal_amount + interest_amount
        ),

    CONSTRAINT chk_installment_balance
        CHECK (
            closing_balance =
                opening_balance - principal_amount
        )
);
