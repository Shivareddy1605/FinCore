
CREATE TABLE loan_application_decisions (
    id UUID PRIMARY KEY,

    application_id UUID NOT NULL,

    decided_by UUID NOT NULL,

    decision VARCHAR(20) NOT NULL,

    reason VARCHAR(1000) NOT NULL,

    decided_at TIMESTAMP WITH TIME ZONE
        NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_decision_application
        FOREIGN KEY (application_id)
        REFERENCES loan_applications(id),

    CONSTRAINT fk_decision_staff
        FOREIGN KEY (decided_by)
        REFERENCES user_accounts(id),

    CONSTRAINT chk_application_decision
        CHECK (decision IN ('APPROVED', 'REJECTED')),

    CONSTRAINT chk_decision_reason
        CHECK (LENGTH(TRIM(reason)) > 0),

    CONSTRAINT uq_application_decision
        UNIQUE (application_id)
);

CREATE INDEX idx_decisions_staff
    ON loan_application_decisions(decided_by);

CREATE INDEX idx_decisions_time
    ON loan_application_decisions(decided_at);
