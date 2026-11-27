-- Module 03 P2: business row + outbox in the same transaction
CREATE TABLE m03_orders (
  id          UUID PRIMARY KEY,
  note        TEXT NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE m03_outbox (
  id            UUID PRIMARY KEY,
  order_id      UUID NOT NULL REFERENCES m03_orders (id),
  payload       TEXT NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at  TIMESTAMPTZ
);

CREATE INDEX idx_m03_outbox_unpublished
  ON m03_outbox (created_at)
  WHERE published_at IS NULL;
