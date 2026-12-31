-- Shared labels for the post wizard; never expose an unpublished association in suggestions.
INSERT INTO tag_type (name, description, color_hex, created_by)
SELECT 'Community', 'Post labels', '#389442', system_user_id FROM system_config
WHERE NOT EXISTS (SELECT 1 FROM tag_type WHERE name = 'Community');
