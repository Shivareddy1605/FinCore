
CREATE TABLE loan_applications (
    id UUID PRIMARY KEY,

    borrower_id UUID NOT NULL,

    requested_amount NUMERIC(15, 2) NOT NULL,

    requested_tenure_months INTEGER NOT NULL,

    purpose VARCHAR(255) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMP WITH TIME ZONE NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_loan_applications_borrower
        FOREIGN KEY (borrower_id)
        REFERENCES user_accounts(id),

    CONSTRAINT chk_loan_applications_amount
        CHECK (requested_amount > 0),

    CONSTRAINT chk_loan_applications_tenure
        CHECK (requested_tenure_months BETWEEN 1 AND 120),

    CONSTRAINT chk_loan_applications_purpose
        CHECK (LENGTH(TRIM(purpose)) > 0),

    CONSTRAINT chk_loan_applications_status
        CHECK (status IN (
            'DRAFT',
            'SUBMITTED',
            'UNDER_REVIEW',
            'APPROVED',
            'REJECTED',
            'CANCELLED'
        ))
);

CREATE INDEX idx_loan_applications_borrower
    ON loan_applications(borrower_id);

CREATE INDEX idx_loan_applications_borrower_status
    ON loan_applications(borrower_id, status);
