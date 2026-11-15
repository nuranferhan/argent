CREATE TABLE IF NOT EXISTS user_notification_preferences (
    user_id VARCHAR(64) PRIMARY KEY,
    order_updates BOOLEAN NOT NULL DEFAULT FALSE,
    price_alerts BOOLEAN NOT NULL DEFAULT FALSE,
    security_notices BOOLEAN NOT NULL DEFAULT FALSE,
    daily_summary BOOLEAN NOT NULL DEFAULT FALSE,
    performance_reports BOOLEAN NOT NULL DEFAULT FALSE,
    contest_updates BOOLEAN NOT NULL DEFAULT FALSE,
    streak_reminders BOOLEAN NOT NULL DEFAULT FALSE,
    watchlist_movements BOOLEAN NOT NULL DEFAULT FALSE,
    product_news BOOLEAN NOT NULL DEFAULT FALSE,
    assistant_credit_renewal BOOLEAN NOT NULL DEFAULT FALSE,
    marketing BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at BIGINT NOT NULL
);
