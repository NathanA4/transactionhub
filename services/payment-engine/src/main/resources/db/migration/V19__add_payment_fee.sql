-- kept on the payment so changing the pricing later doesn't change old fees
-- null until captured, and for payments captured before fees existed
ALTER TABLE payment_intents ADD COLUMN fee BIGINT;

ALTER TABLE payment_intents ADD CONSTRAINT payment_intents_fee_within_captured
    CHECK (fee IS NULL OR (amount_captured IS NOT NULL AND fee BETWEEN 0 AND amount_captured));
