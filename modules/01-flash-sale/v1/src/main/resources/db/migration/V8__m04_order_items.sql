-- Module 04 P2: order items child table for N+1 vs Batch IN vs JOIN demo
CREATE TABLE IF NOT EXISTS m04_order_items (
  id BIGSERIAL PRIMARY KEY,
  order_id BIGINT NOT NULL REFERENCES m04_orders(id) ON DELETE CASCADE,
  sku VARCHAR(64) NOT NULL,
  qty INT NOT NULL,
  price_cents INT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_m04_order_items_order_id ON m04_order_items (order_id);
