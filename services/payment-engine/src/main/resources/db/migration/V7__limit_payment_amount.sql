-- 99,999,999 minor units, so 999,999.99 in a two-decimal currency.
ALTER TABLE payment_intents ADD CONSTRAINT payment_intents_amount_max CHECK (amount <= 99999999);
