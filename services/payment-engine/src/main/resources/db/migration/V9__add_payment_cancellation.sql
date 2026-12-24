ALTER TABLE payment_intents
    ADD COLUMN canceled_at TIMESTAMPTZ,
    ADD COLUMN cancellation_reason VARCHAR(30),
    ADD CONSTRAINT payment_intents_cancellation_reason_valid CHECK (cancellation_reason IN (
        'REQUESTED_BY_CUSTOMER', 'DUPLICATE', 'FRAUDULENT', 'ABANDONED')),
    -- A reason only makes sense on a canceled payment.
    ADD CONSTRAINT payment_intents_reason_needs_cancellation CHECK (cancellation_reason IS NULL OR canceled_at IS NOT NULL);
