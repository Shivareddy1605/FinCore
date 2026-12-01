
CREATE TABLE loan_offer_audit (

    id UUID PRIMARY KEY,

    offer_id UUID NOT NULL,

    performed_by UUID NOT NULL,

    action VARCHAR(30) NOT NULL,

    performed_at TIMESTAMP WITH TIME ZONE
        NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_offer_audit_offer
        FOREIGN KEY (offer_id)
        REFERENCES loan_offers(id),

    CONSTRAINT fk_offer_audit_staff
        FOREIGN KEY (performed_by)
        REFERENCES user_accounts(id),

    CONSTRAINT chk_offer_audit_action
        CHECK (action IN (
            'DRAFT_CREATED',
            'ISSUED',
            'ACCEPTED',
            'EXPIRED',
            'WITHDRAWN'
        ))
);

CREATE INDEX idx_offer_audit_offer_id
    ON loan_offer_audit(offer_id);

CREATE INDEX idx_offer_audit_performed_by
    ON loan_offer_audit(performed_by);

CREATE INDEX idx_offer_audit_performed_at
    ON loan_offer_audit(performed_at);
