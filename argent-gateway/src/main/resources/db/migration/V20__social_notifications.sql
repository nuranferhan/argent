-- Social notifications: likes, comments and new followers are derived live from the existing social tables.
-- The only new state is "when did this user last open the notification bell".
-- Purely additive: no existing table is touched.

CREATE TABLE IF NOT EXISTS social_notification_state (
    user_id VARCHAR(64) PRIMARY KEY,
    last_seen_at BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS social_likes_post_created_idx ON social_likes(post_id, created_at DESC);
CREATE INDEX IF NOT EXISTS social_follows_followee_created_idx ON social_follows(followee_id, created_at DESC);
