-- Moderation is a permission, not a dashboard or role-name check.
INSERT INTO role_permission(role_id, permission_id, created_by)
SELECT r.role_id, p.permission_id, c.system_user_id
FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE r.name='MODERATOR' AND p.name='POST_DELETE_ALL' AND c.system_config_id=1
ON DUPLICATE KEY UPDATE role_id=VALUES(role_id);
