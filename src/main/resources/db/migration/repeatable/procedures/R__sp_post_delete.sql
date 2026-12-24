DROP PROCEDURE IF EXISTS sp_post_delete;
DELIMITER $$
CREATE PROCEDURE sp_post_delete(
    IN p_actor INT UNSIGNED, IN p_id INT UNSIGNED, IN p_revision BIGINT UNSIGNED,
    IN p_draft BOOLEAN
)
BEGIN
    -- The service checks effective permissions. Never let a published-post action
    -- touch drafts, or let a stale confirmation remove a newer revision.
    UPDATE post SET status='ARCHIVED', updated_by=p_actor, revision=revision+1
    WHERE post_id=p_id AND revision=p_revision AND (
        (p_draft AND status='DRAFT' AND created_by=p_actor)
        OR (NOT p_draft AND status='PUBLISHED')
    );
    SELECT ROW_COUNT() AS changed;
END$$
DELIMITER ;
