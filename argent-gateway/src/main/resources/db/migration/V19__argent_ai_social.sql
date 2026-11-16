-- Argent AI social layer: posts, comments, likes, follows, blocks, reports and terms acceptance.
-- Purely additive: no existing table is touched.

CREATE TABLE IF NOT EXISTS social_posts (
    id UUID PRIMARY KEY,
    author_id VARCHAR(64) NOT NULL,
    body VARCHAR(500) NOT NULL,
    symbol VARCHAR(15),
    created_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS social_posts_feed_idx ON social_posts(created_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS social_posts_author_idx ON social_posts(author_id, created_at DESC);
CREATE INDEX IF NOT EXISTS social_posts_symbol_idx ON social_posts(symbol, created_at DESC) WHERE deleted_at IS NULL;

-- Reserved for the future photo feature. Stays empty for now; the API always returns an empty photo list.
CREATE TABLE IF NOT EXISTS social_post_attachments (
    id UUID PRIMARY KEY,
    post_id UUID NOT NULL REFERENCES social_posts(id) ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL DEFAULT 'IMAGE',
    storage_key VARCHAR(255) NOT NULL,
    mime_type VARCHAR(64) NOT NULL,
    width INT NOT NULL DEFAULT 0,
    height INT NOT NULL DEFAULT 0,
    size_bytes BIGINT NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS social_post_attachments_post_idx ON social_post_attachments(post_id);

CREATE TABLE IF NOT EXISTS social_comments (
    id UUID PRIMARY KEY,
    post_id UUID NOT NULL REFERENCES social_posts(id) ON DELETE CASCADE,
    author_id VARCHAR(64) NOT NULL,
    body VARCHAR(300) NOT NULL,
    created_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS social_comments_post_idx ON social_comments(post_id, created_at);
CREATE INDEX IF NOT EXISTS social_comments_author_idx ON social_comments(author_id, created_at DESC);

CREATE TABLE IF NOT EXISTS social_likes (
    post_id UUID NOT NULL REFERENCES social_posts(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (post_id, user_id)
);
CREATE INDEX IF NOT EXISTS social_likes_user_idx ON social_likes(user_id);

CREATE TABLE IF NOT EXISTS social_follows (
    follower_id VARCHAR(64) NOT NULL,
    followee_id VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (follower_id, followee_id),
    CHECK (follower_id <> followee_id)
);
CREATE INDEX IF NOT EXISTS social_follows_followee_idx ON social_follows(followee_id);

CREATE TABLE IF NOT EXISTS social_blocks (
    blocker_id VARCHAR(64) NOT NULL,
    blocked_id VARCHAR(64) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (blocker_id, blocked_id),
    CHECK (blocker_id <> blocked_id)
);
CREATE INDEX IF NOT EXISTS social_blocks_blocked_idx ON social_blocks(blocked_id);

-- kind: POST | COMMENT | USER. target_id is a post/comment UUID or a user id.
CREATE TABLE IF NOT EXISTS social_reports (
    id UUID PRIMARY KEY,
    kind VARCHAR(8) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    reporter_id VARCHAR(64) NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at BIGINT NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'OPEN'
);
CREATE UNIQUE INDEX IF NOT EXISTS social_reports_once_idx ON social_reports(kind, target_id, reporter_id);
CREATE INDEX IF NOT EXISTS social_reports_status_idx ON social_reports(status, created_at DESC);

-- Community rules acceptance, required before a user can post or comment.
CREATE TABLE IF NOT EXISTS social_terms (
    user_id VARCHAR(64) PRIMARY KEY,
    version INT NOT NULL,
    accepted_at BIGINT NOT NULL
);
