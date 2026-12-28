-- payments made before history existed never got a first entry
INSERT INTO payment_status_changes (id, payment_intent_id, sequence, from_status, to_status, changed_at)
SELECT gen_random_uuid(), p.id, 1, NULL, 'REQUIRES_CONFIRMATION', p.created_at
FROM payment_intents p
WHERE NOT EXISTS (SELECT 1 FROM payment_status_changes h WHERE h.payment_intent_id = p.id);

INSERT INTO payment_status_changes (id, payment_intent_id, sequence, from_status, to_status, changed_at)
SELECT gen_random_uuid(), p.id, 2, 'REQUIRES_CONFIRMATION', p.status, p.created_at
FROM payment_intents p
WHERE p.status <> 'REQUIRES_CONFIRMATION'
  AND (SELECT count(*) FROM payment_status_changes h WHERE h.payment_intent_id = p.id) = 1;
