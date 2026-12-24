DROP PROCEDURE IF EXISTS sp_post_create;
DELIMITER $$
CREATE PROCEDURE sp_post_create(
    IN p_author INT UNSIGNED, IN p_type VARCHAR(50),
    IN p_title VARCHAR(255), IN p_body MEDIUMTEXT
)
BEGIN
    INSERT INTO post (post_type_id, created_by, title, body, slug, status)
    SELECT post_type_id, p_author, p_title, p_body, UUID(), 'DRAFT'
    FROM post_type WHERE slug = p_type AND is_system = 1;
    IF ROW_COUNT() <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing configured post type';
    END IF;
    SELECT LAST_INSERT_ID() AS post_id;
END$$
DELIMITER ;
