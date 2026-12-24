-- Every status a payment has had, in order. Rows are only ever added.
CREATE TABLE payment_status_changes (
    id                UUID        PRIMARY KEY,
    payment_intent_id UUID        NOT NULL,
    sequence          INTEGER     NOT NULL,
    from_status       VARCHAR(30),
    to_status         VARCHAR(30) NOT NULL,
    changed_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT payment_status_changes_payment_fk FOREIGN KEY (payment_intent_id) REFERENCES payment_intents (id),
    -- Two requests racing to record the same step cannot both succeed.
    CONSTRAINT payment_status_changes_sequence_unique UNIQUE (payment_intent_id, sequence),
    CONSTRAINT payment_status_changes_sequence_positive CHECK (sequence > 0),
    -- Only the first entry, the creation, has no previous status.
    CONSTRAINT payment_status_changes_first_has_no_from CHECK ((sequence = 1) = (from_status IS NULL))
);

CREATE FUNCTION payment_status_changes_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'payment_status_changes is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER payment_status_changes_no_update_or_delete
    BEFORE UPDATE OR DELETE ON payment_status_changes
    FOR EACH ROW EXECUTE FUNCTION payment_status_changes_append_only();
