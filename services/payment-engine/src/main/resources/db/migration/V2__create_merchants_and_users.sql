-- A merchant is one tenant. Every user belongs to exactly one merchant.
CREATE TABLE merchants (
    id               UUID         PRIMARY KEY,
    name             VARCHAR(120) NOT NULL,
    default_currency VARCHAR(3)   NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT merchants_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT merchants_status_valid CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    CONSTRAINT merchants_default_currency_fk FOREIGN KEY (default_currency) REFERENCES currencies (code)
);

CREATE TABLE users (
    id          UUID         PRIMARY KEY,
    merchant_id UUID         NOT NULL,
    email       VARCHAR(254) NOT NULL,
    full_name   VARCHAR(120) NOT NULL,
    role        VARCHAR(20)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT users_merchant_fk FOREIGN KEY (merchant_id) REFERENCES merchants (id),
    CONSTRAINT users_email_unique UNIQUE (email),
    -- With the unique constraint, this makes emails unique regardless of case.
    CONSTRAINT users_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT users_full_name_not_blank CHECK (btrim(full_name) <> ''),
    CONSTRAINT users_role_valid CHECK (role IN ('OWNER', 'ADMIN', 'DEVELOPER', 'VIEWER'))
);

CREATE INDEX users_merchant_id_idx ON users (merchant_id);
