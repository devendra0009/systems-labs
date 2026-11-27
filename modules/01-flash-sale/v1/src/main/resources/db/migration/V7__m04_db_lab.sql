-- Module 04: DB under load (P1+ orders table)
-- Intentionally starts WITHOUT secondary indexes so P1 can show a real Seq Scan.
CREATE TABLE IF NOT EXISTS m04_orders (
  id BIGSERIAL PRIMARY KEY,
  customer_email VARCHAR(120) NOT NULL,
  status VARCHAR(24) NOT NULL,
  amount_cents INT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
