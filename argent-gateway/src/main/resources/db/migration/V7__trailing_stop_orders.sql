ALTER TABLE orders ADD COLUMN IF NOT EXISTS trail_percent VARCHAR(32);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS trailing_extreme VARCHAR(64);
CREATE INDEX IF NOT EXISTS ix_orders_trailing_pending ON orders (symbol, status, triggered) WHERE type = 'TRAILING_STOP';
