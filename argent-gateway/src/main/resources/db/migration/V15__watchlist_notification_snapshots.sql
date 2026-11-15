CREATE TABLE IF NOT EXISTS watchlist_price_snapshots (
    symbol VARCHAR(32) PRIMARY KEY,
    price NUMERIC(30, 12) NOT NULL CHECK (price > 0),
    observed_at BIGINT NOT NULL,
    snapshot_date VARCHAR(10) NOT NULL
);
