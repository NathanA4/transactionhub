-- one entry per thing that moved money, e.g. a captured payment
CREATE TABLE journal_entries (
    id           UUID         PRIMARY KEY,
    kind         VARCHAR(40)  NOT NULL,
    reference_id UUID         NOT NULL,
    currency     VARCHAR(3)   NOT NULL REFERENCES currencies (code),
    description  VARCHAR(200),
    created_at   TIMESTAMPTZ  NOT NULL,
    -- the same thing can't be booked twice
    CONSTRAINT journal_entries_once_per_reference UNIQUE (kind, reference_id)
);

CREATE TABLE journal_lines (
    id          UUID        PRIMARY KEY,
    entry_id    UUID        NOT NULL REFERENCES journal_entries (id),
    line_number SMALLINT    NOT NULL,
    account_id  UUID        NOT NULL REFERENCES ledger_accounts (id),
    side        VARCHAR(6)  NOT NULL,
    amount      BIGINT      NOT NULL,
    CONSTRAINT journal_lines_side_valid CHECK (side IN ('DEBIT', 'CREDIT')),
    CONSTRAINT journal_lines_amount_positive CHECK (amount > 0),
    CONSTRAINT journal_lines_number_unique UNIQUE (entry_id, line_number)
);

CREATE INDEX journal_lines_account_id_idx ON journal_lines (account_id);

CREATE FUNCTION journal_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER journal_entries_no_update_or_delete
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION journal_append_only();

CREATE TRIGGER journal_lines_no_update_or_delete
    BEFORE UPDATE OR DELETE ON journal_lines
    FOR EACH ROW EXECUTE FUNCTION journal_append_only();

CREATE FUNCTION journal_line_currency_matches() RETURNS trigger AS $$
BEGIN
    IF (SELECT currency FROM ledger_accounts WHERE id = NEW.account_id)
            IS DISTINCT FROM (SELECT currency FROM journal_entries WHERE id = NEW.entry_id) THEN
        RAISE EXCEPTION 'journal line currency does not match its entry' USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER journal_lines_currency_matches
    BEFORE INSERT ON journal_lines
    FOR EACH ROW EXECUTE FUNCTION journal_line_currency_matches();

-- checked at commit so the entry and its lines can be inserted one by one
CREATE FUNCTION journal_entry_balanced() RETURNS trigger AS $$
DECLARE
    checked_id UUID;
    debits     NUMERIC;
    credits    NUMERIC;
    lines      INT;
BEGIN
    IF TG_TABLE_NAME = 'journal_entries' THEN
        checked_id := NEW.id;
    ELSE
        checked_id := NEW.entry_id;
    END IF;

    SELECT coalesce(sum(amount) FILTER (WHERE side = 'DEBIT'), 0),
           coalesce(sum(amount) FILTER (WHERE side = 'CREDIT'), 0),
           count(*)
    INTO debits, credits, lines
    FROM journal_lines WHERE entry_id = checked_id;

    IF lines < 2 OR debits <> credits THEN
        RAISE EXCEPTION 'journal entry % is not balanced', checked_id USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER journal_entries_balanced
    AFTER INSERT ON journal_entries DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION journal_entry_balanced();

CREATE CONSTRAINT TRIGGER journal_lines_balanced
    AFTER INSERT ON journal_lines DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION journal_entry_balanced();
