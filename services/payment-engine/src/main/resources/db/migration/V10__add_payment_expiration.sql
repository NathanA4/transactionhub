-- Payments waiting on the merchant expire if nothing happens in time.
ALTER TABLE payment_intents ADD COLUMN expires_at TIMESTAMPTZ;

UPDATE payment_intents SET expires_at = created_at + INTERVAL '24 hours' WHERE status = 'REQUIRES_CONFIRMATION';
UPDATE payment_intents SET expires_at = created_at + INTERVAL '7 days' WHERE status = 'REQUIRES_CAPTURE';

-- Only the two waiting statuses have a deadline, and both always have one.
ALTER TABLE payment_intents ADD CONSTRAINT payment_intents_expiry_matches_status CHECK (
    (status IN ('REQUIRES_CONFIRMATION', 'REQUIRES_CAPTURE')) = (expires_at IS NOT NULL));

-- The expiry job only ever looks at payments that have a deadline.
CREATE INDEX payment_intents_expires_at_idx ON payment_intents (expires_at) WHERE expires_at IS NOT NULL;
