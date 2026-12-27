-- Decline codes are our own small list now, not whatever text the gateway sent.
UPDATE payment_intents SET decline_code = CASE decline_code
        WHEN 'card_declined' THEN 'CARD_DECLINED'
        WHEN 'insufficient_funds' THEN 'INSUFFICIENT_FUNDS'
        WHEN 'expired_card' THEN 'EXPIRED_CARD'
        WHEN 'unknown_test_card' THEN 'INVALID_PAYMENT_METHOD'
        WHEN 'real_card_number' THEN 'INVALID_PAYMENT_METHOD'
        ELSE 'GENERIC_DECLINE'
    END
WHERE decline_code IS NOT NULL;

ALTER TABLE payment_intents
    ADD CONSTRAINT payment_intents_decline_code_valid CHECK (decline_code IN (
        'CARD_DECLINED', 'INSUFFICIENT_FUNDS', 'EXPIRED_CARD', 'INVALID_PAYMENT_METHOD', 'GENERIC_DECLINE')),
    -- Every declined payment says why.
    ADD CONSTRAINT payment_intents_decline_needs_code CHECK (status <> 'DECLINED' OR decline_code IS NOT NULL);
