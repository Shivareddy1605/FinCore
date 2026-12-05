
-- V18: Enforce a single active loan offer per application.
--
-- An application may have multiple draft and historical
-- offer versions, but only one ISSUED or ACCEPTED offer.
--
-- This protects the business invariant even when
-- application-level validation is bypassed.

CREATE UNIQUE INDEX uq_loan_offers_single_active_offer
    ON loan_offers (application_id)
    WHERE status IN ('ISSUED', 'ACCEPTED');
