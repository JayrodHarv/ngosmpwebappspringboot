DROP PROCEDURE IF EXISTS sp_user_register;
DELIMITER $$
CREATE PROCEDURE sp_user_register(
    IN p_email VARCHAR(255), IN p_display_name VARCHAR(50),
    IN p_password_hash VARCHAR(255), OUT p_user_id INT
)
BEGIN
    -- UserService owns the transaction, including default role assignment.
    INSERT INTO user (email, display_name, password_hash)
    VALUES (p_email, p_display_name, p_password_hash);
    SET p_user_id = LAST_INSERT_ID();

    INSERT INTO user_role (user_id, role_id, created_by)
    SELECT p_user_id, r.role_id, c.system_user_id
    FROM role r CROSS JOIN system_config c
    WHERE r.name = 'USER' AND c.system_config_id = 1;

    IF ROW_COUNT() <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing registration defaults';
    END IF;
END$$
DELIMITER ;
