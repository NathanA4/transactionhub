-- How a payment is confirmed and what the gateway said about it.
ALTER TABLE payment_intents
    -- AUTOMATIC collects the money as soon as it is approved. MANUAL holds it until the merchant captures.
    ADD COLUMN capture_method VARCHAR(10) NOT NULL DEFAULT 'AUTOMATIC',
    -- Always a test card token such as tok_visa. Card numbers are refused before they get here.
    ADD COLUMN payment_method VARCHAR(40),
    ADD COLUMN gateway_authorization_id VARCHAR(100),
    ADD COLUMN decline_code VARCHAR(50),
    ADD CONSTRAINT payment_intents_capture_method_valid CHECK (capture_method IN ('AUTOMATIC', 'MANUAL')),
    ADD CONSTRAINT payment_intents_payment_method_is_token CHECK (payment_method ~ '^tok_[a-z0-9_]+$'),
    ADD CONSTRAINT payment_intents_decline_code_needs_decline CHECK (decline_code IS NULL OR status = 'DECLINED');

ALTER TABLE payment_intents ALTER COLUMN capture_method DROP DEFAULT;
