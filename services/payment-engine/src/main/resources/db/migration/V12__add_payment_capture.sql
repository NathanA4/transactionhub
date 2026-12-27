-- How much was actually collected, and when. Can be less than the amount when only part is captured.
ALTER TABLE payment_intents
    ADD COLUMN amount_captured BIGINT,
    ADD COLUMN captured_at TIMESTAMPTZ;

UPDATE payment_intents SET amount_captured = amount, captured_at = created_at WHERE status = 'SUCCEEDED';

ALTER TABLE payment_intents
    ADD CONSTRAINT payment_intents_amount_captured_range CHECK (amount_captured > 0 AND amount_captured <= amount),
    -- A succeeded payment always says what it collected, and nothing else does.
    ADD CONSTRAINT payment_intents_capture_matches_status CHECK (
        (status = 'SUCCEEDED') = (captured_at IS NOT NULL)
        AND (amount_captured IS NULL) = (captured_at IS NULL));
