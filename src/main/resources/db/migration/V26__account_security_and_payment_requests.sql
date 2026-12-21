CREATE TABLE account_preferences (
  user_id UUID PRIMARY KEY REFERENCES user_accounts(id) ON DELETE CASCADE,
  city VARCHAR(80) NOT NULL DEFAULT '',
  occupation VARCHAR(60) NOT NULL DEFAULT '',
  photo TEXT NOT NULL DEFAULT '' CHECK(length(photo)<=100000),
  verified_at timestamptz,
  reset_at timestamptz
);
CREATE TABLE account_codes (
  user_id UUID REFERENCES user_accounts(id) ON DELETE CASCADE,
  purpose VARCHAR(8) CHECK(purpose IN ('reset','verify')),
  digest TEXT NOT NULL,
  expires_at timestamptz NOT NULL,
  attempts integer NOT NULL DEFAULT 0,
  sent_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(user_id,purpose)
);
-- One open request per disbursed loan. The ledger advances the request automatically.
CREATE VIEW demo_payment_requests AS
SELECT DISTINCT ON (d.offer_id) a.borrower_id, a.id AS application_id, d.offer_id, a.purpose,
       s.installment_number, s.installment_amount,
       ((d.recorded_at AT TIME ZONE 'Asia/Kolkata') + make_interval(months=>s.installment_number))::date AS due_date
FROM loan_demo_disbursements d
JOIN loan_offers o ON o.id=d.offer_id
JOIN loan_applications a ON a.id=o.application_id
JOIN loan_offer_repayment_schedule s ON s.offer_id=d.offer_id
LEFT JOIN loan_demo_installment_payments p ON p.offer_id=s.offer_id AND p.installment_number=s.installment_number
WHERE p.offer_id IS NULL
ORDER BY d.offer_id,s.installment_number;
ALTER TABLE user_accounts ADD COLUMN token_version integer NOT NULL DEFAULT 0;
