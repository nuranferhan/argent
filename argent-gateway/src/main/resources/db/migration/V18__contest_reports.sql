-- User reports about contests or participants (Google Play requires an in-app report mechanism for user-generated content).
CREATE TABLE IF NOT EXISTS contest_reports (
    id UUID PRIMARY KEY,
    contest_id UUID NOT NULL REFERENCES paper_contests(id) ON DELETE CASCADE,
    reporter_id VARCHAR(64) NOT NULL,
    target_name VARCHAR(80) NOT NULL DEFAULT '',
    reason VARCHAR(300) NOT NULL,
    created_at BIGINT NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'OPEN'
);
CREATE INDEX IF NOT EXISTS contest_reports_contest_idx ON contest_reports(contest_id, created_at);
CREATE UNIQUE INDEX IF NOT EXISTS contest_reports_once_idx ON contest_reports(contest_id, reporter_id, target_name);
