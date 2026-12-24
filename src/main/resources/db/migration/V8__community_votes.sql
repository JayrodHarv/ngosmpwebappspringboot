-- Reject stale ballots after a re-cast, even when the choices stay the same.
ALTER TABLE vote ADD COLUMN round_number INT UNSIGNED NOT NULL DEFAULT 1;

-- The user stories allow ordinary players to create and manage their own votes.
INSERT INTO role_permission(role_id, permission_id, created_by)
SELECT r.role_id, p.permission_id, c.system_user_id
FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE r.name IN ('USER','MODERATOR') AND c.system_config_id=1
  AND p.name IN ('VOTE_CREATE','VOTE_EDIT_OWN','VOTE_DELETE_OWN')
ON DUPLICATE KEY UPDATE role_id=VALUES(role_id);
