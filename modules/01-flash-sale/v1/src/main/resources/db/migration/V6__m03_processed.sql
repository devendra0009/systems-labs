-- Module 03 P4: idempotent consumer — remember event ids we already applied
CREATE TABLE m03_processed (
  event_id      TEXT PRIMARY KEY,
  processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
