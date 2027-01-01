CREATE TABLE refunds (
    id                UUID        PRIMARY KEY,
    payment_intent_id UUID        NOT NULL REFERENCES payment_intents (id),
    amount            BIGINT      NOT NULL CHECK (amount > 0),
    reason            VARCHAR(30),
    created_at        TIMESTAMPTZ NOT NULL
);

CREATE INDEX refunds_payment_intent_id_idx ON refunds (payment_intent_id);

ALTER TABLE payment_intents ADD COLUMN amount_refunded BIGINT NOT NULL DEFAULT 0;

-- last line of defense, a payment can never give back more than it took
ALTER TABLE payment_intents ADD CONSTRAINT payment_intents_refunded_within_captured
    CHECK (amount_refunded BETWEEN 0 AND coalesce(amount_captured, 0));
