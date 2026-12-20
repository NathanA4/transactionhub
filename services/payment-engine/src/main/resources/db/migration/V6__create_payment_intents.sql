-- A payment intent tracks one payment from creation to its final outcome.
CREATE TABLE payment_intents (
    id          UUID         PRIMARY KEY,
    merchant_id UUID         NOT NULL,
    amount      BIGINT       NOT NULL,
    currency    VARCHAR(3)   NOT NULL,
    status      VARCHAR(30)  NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL,
    CONSTRAINT payment_intents_merchant_fk FOREIGN KEY (merchant_id) REFERENCES merchants (id),
    CONSTRAINT payment_intents_currency_fk FOREIGN KEY (currency) REFERENCES currencies (code),
    CONSTRAINT payment_intents_amount_positive CHECK (amount > 0),
    CONSTRAINT payment_intents_status_valid CHECK (status IN (
        'REQUIRES_CONFIRMATION', 'PROCESSING', 'REQUIRES_CAPTURE', 'SUCCEEDED', 'DECLINED', 'CANCELED', 'EXPIRED'))
);

-- IDs are time-ordered, so this also lists a merchant's payments from newest to oldest.
CREATE INDEX payment_intents_merchant_id_idx ON payment_intents (merchant_id, id);
