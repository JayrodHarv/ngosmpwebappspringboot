INSERT INTO permission(name, description) VALUES ('POST_VIEW', 'View published posts')
ON DUPLICATE KEY UPDATE name=VALUES(name);

INSERT INTO role_permission(role_id, permission_id, created_by)
SELECT r.role_id, p.permission_id, c.system_user_id
FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE c.system_config_id=1 AND (r.name='ADMIN'
    OR (r.name='MODERATOR' AND p.name IN ('POST_EDIT_ALL','BUILD_EDIT_ALL')))
ON DUPLICATE KEY UPDATE role_id=VALUES(role_id);
