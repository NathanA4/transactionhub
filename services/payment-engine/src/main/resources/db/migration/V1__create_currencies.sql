-- Supported currencies. Amounts are stored as integer minor units, and minor_unit_digits
-- says how many of those digits are decimals (2 for USD, 0 for JPY).
CREATE TABLE currencies (
    code              VARCHAR(3)  PRIMARY KEY,
    name              TEXT        NOT NULL,
    minor_unit_digits INTEGER     NOT NULL,
    CONSTRAINT currencies_code_format CHECK (code ~ '^[A-Z]{3}$'),
    CONSTRAINT currencies_minor_unit_digits_range CHECK (minor_unit_digits BETWEEN 0 AND 4)
);

INSERT INTO currencies (code, name, minor_unit_digits) VALUES
    ('AUD', 'Australian Dollar', 2),
    ('CAD', 'Canadian Dollar',   2),
    ('EUR', 'Euro',              2),
    ('GBP', 'Pound Sterling',    2),
    ('JPY', 'Japanese Yen',      0),
    ('USD', 'US Dollar',         2);
