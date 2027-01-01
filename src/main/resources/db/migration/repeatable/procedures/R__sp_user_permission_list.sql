DROP PROCEDURE IF EXISTS sp_user_permission_list;
DELIMITER $$
CREATE PROCEDURE sp_user_permission_list(IN p_user_id INT)
BEGIN
    -- ADMIN always includes the entire permission catalog, including future additions.
    SELECT p.permission_id, p.name, p.description
    FROM permission p
    LEFT JOIN user_permission up ON up.permission_id = p.permission_id AND up.user_id = p_user_id
    WHERE EXISTS (
        SELECT 1 FROM user_role ur JOIN role r USING(role_id)
        WHERE ur.user_id=p_user_id AND r.name='ADMIN'
    ) OR up.effect = 'GRANT' OR (up.effect IS NULL AND EXISTS (
        SELECT 1 FROM user_role ur
        JOIN role_permission rp ON rp.role_id = ur.role_id
        WHERE ur.user_id = p_user_id AND rp.permission_id = p.permission_id
    ))
    ORDER BY p.name;
END$$
DELIMITER ;
