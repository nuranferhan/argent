-- Contest rules, private invitations, recurrence and auto-finalised results.
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS description VARCHAR(400) NOT NULL DEFAULT '';
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS allowed_markets VARCHAR(64) NOT NULL DEFAULT 'BIST,CRYPTO,US_EQUITY';
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS commission_bps NUMERIC(10, 4) NOT NULL DEFAULT 0;
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS short_allowed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS margin_allowed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS max_return_pct NUMERIC(12, 2) NOT NULL DEFAULT 1000;
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS invite_code VARCHAR(16);
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS recurrence VARCHAR(8) NOT NULL DEFAULT 'NONE';
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS finalized_at BIGINT;
ALTER TABLE paper_contests ADD COLUMN IF NOT EXISTS next_contest_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS paper_contests_invite_idx ON paper_contests(invite_code) WHERE invite_code IS NOT NULL;

CREATE TABLE IF NOT EXISTS paper_contest_results (
    contest_id UUID NOT NULL REFERENCES paper_contests(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL,
    rank INT NOT NULL,
    return_pct NUMERIC(20, 8) NOT NULL,
    flagged BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (contest_id, user_id)
);
CREATE INDEX IF NOT EXISTS paper_contest_results_user_idx ON paper_contest_results(user_id);

-- Badges, daily activity (streaks) and admin-editable lessons.
CREATE TABLE IF NOT EXISTS user_badges (
    user_id VARCHAR(64) NOT NULL,
    badge_code VARCHAR(48) NOT NULL,
    earned_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, badge_code)
);

CREATE TABLE IF NOT EXISTS user_activity_days (
    user_id VARCHAR(64) NOT NULL,
    day BIGINT NOT NULL,
    PRIMARY KEY (user_id, day)
);

CREATE TABLE IF NOT EXISTS learning_lessons (
    id VARCHAR(64) PRIMARY KEY,
    sort_order INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    content TEXT NOT NULL,
    updated_at BIGINT NOT NULL
);
