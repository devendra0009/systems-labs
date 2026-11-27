-- Optimistic locking (lab v3): bump version on every successful stock change.
ALTER TABLE products
  ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 0;
