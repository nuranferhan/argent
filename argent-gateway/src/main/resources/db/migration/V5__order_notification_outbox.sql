CREATE TABLE IF NOT EXISTS order_notification_outbox (
    id VARCHAR(64) PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL,
    order_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    delivered_at BIGINT NULL,
    CONSTRAINT ux_order_notification_event_order UNIQUE (event_id, order_id)
);

CREATE INDEX IF NOT EXISTS ix_order_notification_pending
    ON order_notification_outbox (delivered_at, created_at);

CREATE TABLE IF NOT EXISTS order_notification_cursor (
    id INTEGER PRIMARY KEY,
    last_sequence BIGINT NOT NULL
);

INSERT INTO order_notification_cursor (id, last_sequence)
VALUES (1, 0)
ON CONFLICT (id) DO NOTHING;
