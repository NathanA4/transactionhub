-- Optimistic locking: an update based on stale data fails instead of overwriting newer changes.
ALTER TABLE merchants ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
