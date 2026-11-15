ALTER TABLE orders ADD COLUMN IF NOT EXISTS order_group_id VARCHAR(64);

CREATE TABLE IF NOT EXISTS order_groups (
    id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    group_type VARCHAR(16) NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    winner_order_id VARCHAR(64),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_order_groups_user_created ON order_groups(user_id, created_at DESC);
