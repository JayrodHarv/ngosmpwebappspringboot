-- MariaDB preserves existing event dates at midnight UTC.
ALTER TABLE post MODIFY COLUMN event_date DATETIME NULL;
ALTER TABLE tag ADD COLUMN revision BIGINT UNSIGNED NOT NULL DEFAULT 0;

INSERT INTO role_permission(role_id,permission_id,created_by)
SELECT r.role_id,p.permission_id,c.system_user_id
FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE c.system_config_id=1 AND r.name IN ('ADMIN','MODERATOR') AND p.name='TAG_EDIT_ALL'
  AND NOT EXISTS (SELECT 1 FROM role_permission rp
                  WHERE rp.role_id=r.role_id AND rp.permission_id=p.permission_id);
