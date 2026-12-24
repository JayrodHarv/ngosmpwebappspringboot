DROP PROCEDURE IF EXISTS sp_post_update;
DELIMITER $$
CREATE PROCEDURE sp_post_update(
    IN p_author INT UNSIGNED, IN p_id INT UNSIGNED, IN p_revision BIGINT UNSIGNED,
    IN p_title VARCHAR(255), IN p_body MEDIUMTEXT, IN p_publish BOOLEAN
)
BEGIN
    -- Saving the last edits and publishing must be one conditional write.
    UPDATE post
    SET title = p_title, body = p_body, updated_by = p_author,
        revision = revision + 1,
        published_at = IF(p_publish, CURRENT_TIMESTAMP, NULL),
        status = IF(p_publish, 'PUBLISHED', 'DRAFT')
    WHERE post_id = p_id AND created_by = p_author
      AND status = 'DRAFT' AND revision = p_revision;
    SELECT ROW_COUNT() AS changed;
END$$
DELIMITER ;
