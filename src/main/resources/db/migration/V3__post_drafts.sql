-- Names can repeat. A stable slug and numeric ID identify each story.
ALTER TABLE post
    DROP INDEX uq_post_title,
    ADD COLUMN revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD INDEX idx_feed (status, pinned, published_at, post_id),
    ADD INDEX idx_my_drafts (created_by, status, updated_at, post_id);
