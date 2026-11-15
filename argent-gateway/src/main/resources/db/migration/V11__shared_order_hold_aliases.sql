CREATE TABLE IF NOT EXISTS order_hold_aliases (
    order_id VARCHAR(64) PRIMARY KEY,
    hold_order_id VARCHAR(64) NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_order_hold_aliases_hold ON order_hold_aliases(hold_order_id);
