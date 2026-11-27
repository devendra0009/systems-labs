-- v1 schema: intentionally allows negative stock so oversell is visible.
-- See docs/adr/0006-v1-allow-negative-stock.md

CREATE TABLE products (
  id          TEXT PRIMARY KEY,
  name        TEXT NOT NULL,
  stock       INT  NOT NULL,
  initial_stock INT NOT NULL,
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE reservations (
  id           UUID PRIMARY KEY,
  product_id   TEXT NOT NULL REFERENCES products(id),
  status       TEXT NOT NULL CHECK (status IN ('PENDING', 'CONFIRMED', 'EXPIRED')),
  expires_at   TIMESTAMPTZ NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_reservations_expiry
  ON reservations (status, expires_at)
  WHERE status = 'PENDING';

CREATE TABLE orders (
  id              UUID PRIMARY KEY,
  reservation_id  UUID NOT NULL UNIQUE REFERENCES reservations(id),
  product_id      TEXT NOT NULL REFERENCES products(id),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE idempotency_keys (
  key              TEXT PRIMARY KEY,
  request_hash     TEXT NOT NULL,
  status           TEXT NOT NULL CHECK (status IN ('STARTED', 'DONE')),
  response_status  INT,
  response_body    JSONB,
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Kafka seam: written, never published in v1
CREATE TABLE outbox (
  id              UUID PRIMARY KEY,
  aggregate_type  TEXT NOT NULL,
  aggregate_id    TEXT NOT NULL,
  event_type      TEXT NOT NULL,
  payload         JSONB NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at    TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished
  ON outbox (created_at)
  WHERE published_at IS NULL;
