CREATE TABLE IF NOT EXISTS app_notification_outbox (
    id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    category VARCHAR(32) NOT NULL,
    dedupe_key VARCHAR(160) NOT NULL UNIQUE,
    created_at BIGINT NOT NULL,
    delivered_at BIGINT NULL,
    CONSTRAINT ck_app_notification_category CHECK (category IN (
        'price_alerts', 'contest_updates', 'daily_summary', 'performance_reports',
        'streak_reminders', 'watchlist_movements', 'product_news',
        'assistant_credit_renewal', 'marketing'
    ))
);

CREATE INDEX IF NOT EXISTS ix_app_notification_pending
    ON app_notification_outbox (delivered_at, created_at);

CREATE INDEX IF NOT EXISTS ix_app_notification_user_category_created
    ON app_notification_outbox (user_id, category, created_at DESC);
