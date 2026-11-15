CREATE TABLE IF NOT EXISTS personal_portfolios (
    tenant_id VARCHAR(64) PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    UNIQUE (user_id, name)
);

CREATE INDEX IF NOT EXISTS ix_personal_portfolios_user ON personal_portfolios(user_id, created_at);
