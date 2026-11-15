ALTER TABLE paper_contest_entries
    ALTER COLUMN baseline_usd DROP NOT NULL;

ALTER TABLE paper_contest_entries
    ADD COLUMN baseline_status VARCHAR(16) NOT NULL DEFAULT 'WAITING'
        CHECK (baseline_status IN ('WAITING', 'READY', 'MISSED'));

-- Historic entries have no contest-start snapshot and must not be ranked.
UPDATE paper_contest_entries SET baseline_status = 'MISSED' WHERE baseline_usd IS NOT NULL;
