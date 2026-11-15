ALTER TABLE orders ADD COLUMN IF NOT EXISTS stop_price VARCHAR(64);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS triggered BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX IF NOT EXISTS ix_orders_conditional_pending ON orders (symbol, status, triggered, type);
