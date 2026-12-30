CREATE TABLE idempotency_keys (
    id               UUID         PRIMARY KEY,
    merchant_id      UUID         NOT NULL REFERENCES merchants (id),
    idempotency_key  VARCHAR(255) NOT NULL,
    request_method   VARCHAR(10)  NOT NULL,
    request_path     VARCHAR(500) NOT NULL,
    -- null while the first request is still running
    response_status  INT,
    response_body    TEXT,
    created_at       TIMESTAMPTZ  NOT NULL,
    expires_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT idempotency_keys_unique_per_merchant UNIQUE (merchant_id, idempotency_key),
    CONSTRAINT idempotency_keys_response_complete CHECK ((response_status IS NULL) = (response_body IS NULL))
);

CREATE INDEX idempotency_keys_expires_at_idx ON idempotency_keys (expires_at);
