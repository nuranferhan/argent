CREATE TABLE IF NOT EXISTS user_watchlists (
    id UUID PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    name VARCHAR(48) NOT NULL,
    created_at BIGINT NOT NULL,
    UNIQUE (user_id, name)
);
CREATE TABLE IF NOT EXISTS user_watchlist_symbols (
    watchlist_id UUID NOT NULL REFERENCES user_watchlists(id) ON DELETE CASCADE,
    symbol VARCHAR(32) NOT NULL,
    added_at BIGINT NOT NULL,
    PRIMARY KEY (watchlist_id, symbol)
);
CREATE TABLE IF NOT EXISTS trade_journal (
    trade_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    note VARCHAR(2000) NOT NULL DEFAULT '',
    tags VARCHAR(500) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (trade_id, user_id)
);
CREATE TABLE IF NOT EXISTS user_simulation_preferences (
    user_id VARCHAR(64) PRIMARY KEY,
    commission_bps NUMERIC(8,4) NOT NULL DEFAULT 0,
    slippage_bps NUMERIC(8,4) NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL
);
CREATE TABLE IF NOT EXISTS user_learning_progress (
    user_id VARCHAR(64) NOT NULL,
    lesson_id VARCHAR(64) NOT NULL,
    completed_at BIGINT NOT NULL,
    quiz_score INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, lesson_id)
);
