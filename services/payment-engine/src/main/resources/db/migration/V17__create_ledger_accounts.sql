-- merchant_id is null for the platform's own accounts
CREATE TABLE ledger_accounts (
    id          UUID        PRIMARY KEY,
    merchant_id UUID        REFERENCES merchants (id),
    type        VARCHAR(30) NOT NULL,
    currency    VARCHAR(3)  NOT NULL REFERENCES currencies (code),
    created_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT ledger_accounts_type_valid
        CHECK (type IN ('MERCHANT_PENDING', 'MERCHANT_AVAILABLE', 'GATEWAY_CLEARING', 'PLATFORM_FEES')),
    CONSTRAINT ledger_accounts_owner_matches_type
        CHECK ((merchant_id IS NOT NULL) = (type IN ('MERCHANT_PENDING', 'MERCHANT_AVAILABLE'))),
    CONSTRAINT ledger_accounts_unique UNIQUE NULLS NOT DISTINCT (merchant_id, type, currency)
);

INSERT INTO ledger_accounts (id, merchant_id, type, currency, created_at)
SELECT gen_random_uuid(), m.id, t.type, m.default_currency, now()
FROM merchants m
CROSS JOIN (VALUES ('MERCHANT_PENDING'), ('MERCHANT_AVAILABLE')) AS t (type);
