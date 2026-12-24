-- No automatic promotion. An operator chooses the first admin.
INSERT INTO permission(name, description) VALUES
    ('ADMIN_DASHBOARD', 'Open the staff overview'),
    ('COMMENT_CREATE', 'Comment and reply on published posts'),
    ('COMMENT_EDIT_OWN', 'Edit your own comments'),
    ('COMMENT_DELETE_OWN', 'Delete your own comments');

INSERT INTO role(name, description, color_hex, created_by, updated_by)
SELECT 'MODERATOR', 'Manage players and community roles, but not staff access', '#9785DB', system_user_id, system_user_id
FROM system_config WHERE system_config_id=1;

INSERT INTO role_permission(role_id, permission_id, created_by)
SELECT r.role_id, p.permission_id, c.system_user_id FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE c.system_config_id=1 AND (
    (r.name IN ('USER','ADMIN') AND p.name IN ('COMMENT_CREATE','COMMENT_EDIT_OWN','COMMENT_DELETE_OWN'))
    OR (r.name='ADMIN' AND p.name='ADMIN_DASHBOARD')
    OR (r.name='MODERATOR' AND p.name IN ('ADMIN_DASHBOARD','USER_LIST_VIEW','USER_LOCK',
        'ROLE_CREATE','ROLE_VIEW','ROLE_EDIT','ROLE_DELETE','ROLE_ASSIGN','PERMISSION_VIEW','PERMISSION_ASSIGN'))
);

INSERT INTO role_permission(role_id, permission_id, created_by)
SELECT m.role_id, rp.permission_id, m.created_by FROM role m CROSS JOIN role base
JOIN role_permission rp ON rp.role_id=base.role_id WHERE m.name='MODERATOR' AND base.name='USER';
