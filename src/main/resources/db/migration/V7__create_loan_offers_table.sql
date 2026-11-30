
CREATE TABLE loan_offers (
    id UUID PRIMARY KEY,

    application_id UUID NOT NULL,

    version INTEGER NOT NULL,

    principal_amount NUMERIC(15,2) NOT NULL,

    annual_interest_rate NUMERIC(7,4) NOT NULL,

    tenure_months INTEGER NOT NULL,

    total_interest NUMERIC(15,2) NOT NULL,

    total_repayment NUMERIC(15,2) NOT NULL,

    status VARCHAR(20) NOT NULL
        DEFAULT 'DRAFT',

    created_at TIMESTAMP WITH TIME ZONE
        NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_loan_offers_application
        FOREIGN KEY (application_id)
        REFERENCES loan_applications(id),

    CONSTRAINT uq_offer_application_version
        UNIQUE (application_id, version),

    CONSTRAINT chk_offer_version
        CHECK (version >= 1),

    CONSTRAINT chk_offer_principal
        CHECK (principal_amount > 0),

    CONSTRAINT chk_offer_interest_rate
        CHECK (annual_interest_rate >= 0),

    CONSTRAINT chk_offer_tenure
        CHECK (tenure_months BETWEEN 1 AND 120),

    CONSTRAINT chk_offer_total_interest
        CHECK (total_interest >= 0),

    CONSTRAINT chk_offer_total_repayment
        CHECK (total_repayment >= principal_amount),

    CONSTRAINT chk_offer_status
        CHECK (status IN (
            'DRAFT',
            'ISSUED',
            'ACCEPTED',
            'EXPIRED',
            'WITHDRAWN'
        ))
);

CREATE INDEX idx_loan_offers_application
    ON loan_offers(application_id);
