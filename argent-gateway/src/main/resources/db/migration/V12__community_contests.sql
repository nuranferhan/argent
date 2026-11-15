CREATE TABLE IF NOT EXISTS paper_contests (
    id UUID PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    starts_at BIGINT NOT NULL,
    ends_at BIGINT NOT NULL,
    created_by VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS paper_contest_entries (
    contest_id UUID NOT NULL REFERENCES paper_contests(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL,
    account_id VARCHAR(64) NOT NULL,
    joined_at BIGINT NOT NULL,
    baseline_usd NUMERIC(38, 12) NOT NULL CHECK (baseline_usd > 0),
    PRIMARY KEY (contest_id, user_id),
    UNIQUE (contest_id, account_id)
);

CREATE INDEX IF NOT EXISTS paper_contest_entries_account_idx ON paper_contest_entries(account_id);
