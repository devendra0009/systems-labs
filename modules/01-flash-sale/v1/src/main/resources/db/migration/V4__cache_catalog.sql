-- Module 02 — hot catalog row for cache-aside lab (separate from flash-sale stock)
CREATE TABLE IF NOT EXISTS catalog_items (
  id          TEXT PRIMARY KEY,
  name        TEXT NOT NULL,
  description TEXT NOT NULL,
  price_cents INT  NOT NULL,
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO catalog_items (id, name, description, price_cents)
VALUES (
  'hot-gadget',
  'Hot Gadget',
  'Popular product everyone reads — perfect for a cache demo.',
  4999
)
ON CONFLICT (id) DO NOTHING;
