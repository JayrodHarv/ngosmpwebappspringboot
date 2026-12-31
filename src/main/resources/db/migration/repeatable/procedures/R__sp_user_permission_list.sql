DROP PROCEDURE IF EXISTS sp_user_permission_list;
DELIMITER $$
CREATE PROCEDURE sp_user_permission_list(IN p_user_id INT)
BEGIN
    -- An explicit override takes precedence over every inherited role.
    SELECT p.permission_id, p.name, p.description
    FROM permission p
    LEFT JOIN user_permission up ON up.permission_id = p.permission_id AND up.user_id = p_user_id
    WHERE up.effect = 'GRANT' OR (up.effect IS NULL AND EXISTS (
        SELECT 1 FROM user_role ur
        JOIN role_permission rp ON rp.role_id = ur.role_id
        WHERE ur.user_id = p_user_id AND rp.permission_id = p.permission_id
    ))
    ORDER BY p.name;
END$$
DELIMITER ;
