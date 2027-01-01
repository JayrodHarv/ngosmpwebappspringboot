DROP PROCEDURE IF EXISTS sp_post_list;
DELIMITER $$
CREATE PROCEDURE sp_post_list(IN p_draft_owner INT UNSIGNED, IN p_limit INT, IN p_offset BIGINT,
                              IN p_type VARCHAR(50), IN p_search VARCHAR(120), IN p_sort VARCHAR(15), IN p_world INT UNSIGNED)
BEGIN
    SELECT p.post_id, p.title, LEFT(p.body, 280) AS body, pt.slug AS type_slug, u.display_name, u.pfp_image_id,
           (SELECT COUNT(*) FROM post_comment pc JOIN message m USING (message_id)
            WHERE pc.post_id=p.post_id AND m.message_type='COMMENT') AS comment_count,
           p.like_count, p.revision, p.published_at, p.updated_at, p.created_by,
           b.x_coord, b.y_coord, b.z_coord, b.date_built,
           w.post_id AS world_id, w.title AS world_title, wc.hex AS world_color, p.event_date, pc.hex AS timeline_color,
           EXISTS(SELECT 1 FROM system_user su WHERE su.user_id=p.created_by) AS system_author,
           (SELECT GROUP_CONCAT(CONCAT(t.tag_id, ':', COALESCE(tc.hex,''), ':', t.name) ORDER BY link.sort_order SEPARATOR ', ')
            FROM post_tag link JOIN tag t ON t.tag_id = link.tag_id
            LEFT JOIN post_color tc ON tc.tag_id=t.tag_id
            WHERE link.post_id = p.post_id) AS tags
    FROM post p
    JOIN post_type pt ON pt.post_type_id = p.post_type_id
    JOIN user u ON u.user_id = p.created_by
    LEFT JOIN build b ON b.build_id = p.post_id
    LEFT JOIN post w ON w.post_id=p.world_id AND w.status='PUBLISHED'
    LEFT JOIN post_color wc ON wc.world_id=w.post_id
    LEFT JOIN post_color pc ON pc.world_id=p.post_id
    WHERE ((p_draft_owner IS NULL AND p.status = 'PUBLISHED') OR
          (p.created_by = p_draft_owner AND p.status = 'DRAFT'))
      AND (p_type = '' OR pt.slug = p_type)
      AND (p_world IS NULL OR w.post_id=p_world)
      AND (p_search = '' OR LOCATE(p_search, p.title) OR LOCATE(p_search, p.body)
           OR LOCATE(p_search, u.display_name) OR EXISTS (
                SELECT 1 FROM post_tag link JOIN tag t ON t.tag_id = link.tag_id
                WHERE link.post_id = p.post_id AND LOCATE(p_search, t.name)))
    ORDER BY CASE WHEN p_sort = 'likes' THEN p.like_count END DESC,
             p.pinned DESC,
             CASE WHEN p_sort = 'oldest' THEN COALESCE(p.published_at, p.updated_at) END ASC,
             CASE WHEN p_sort = 'oldest' THEN p.post_id END ASC,
             CASE WHEN p_sort = 'title' THEN p.title END ASC,
             COALESCE(p.published_at, p.updated_at) DESC, p.post_id DESC
    LIMIT p_limit OFFSET p_offset;
END$$
DELIMITER ;
