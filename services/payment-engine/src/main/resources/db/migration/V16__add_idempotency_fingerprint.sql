-- keys saved before this have no fingerprint and are just replayed like before
ALTER TABLE idempotency_keys ADD COLUMN request_fingerprint CHAR(64);
