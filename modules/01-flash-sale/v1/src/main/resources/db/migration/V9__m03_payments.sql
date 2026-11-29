-- Module 03 P7/P8: a fake external payment provider and our own "already processed" table.
-- provider: money actually moved. idem_key is the provider-side idempotency key.
CREATE TABLE m03_provider_charges (
  idem_key      TEXT PRIMARY KEY,
  payment_id    TEXT NOT NULL,
  amount_pence  INT NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- our side: payment ids we have already charged (checked before we charge again)
CREATE TABLE m03_processed_payments (
  payment_id    TEXT PRIMARY KEY,
  processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
