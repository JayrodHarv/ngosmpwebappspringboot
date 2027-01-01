package com.jayrodharv.ngosmpwebappspringboot.dao;

import java.util.List;
import java.util.Optional;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PostDAO {
    private final JdbcTemplate jdbc;
    private static final RowMapper<PostView> POST = (rs, row) -> new PostView(
            rs.getLong("post_id"), rs.getString("title"), rs.getString("body"),
            rs.getString("type_slug"), rs.getString("display_name"),
            rs.getObject("pfp_image_id", Long.class), rs.getLong("comment_count"), rs.getLong("like_count"), rs.getLong("revision"),
            rs.getObject("published_at", java.time.LocalDateTime.class),
            rs.getObject("updated_at", java.time.LocalDateTime.class),
            rs.getInt("created_by"), rs.getString("tags"), rs.getObject("x_coord", Integer.class),
            rs.getObject("y_coord", Integer.class), rs.getObject("z_coord", Integer.class),
            rs.getObject("date_built", java.time.LocalDate.class));

    public long create(int author, String type, PostForm form) {
        return jdbc.queryForObject("CALL sp_post_create(?, ?, ?, ?)", Long.class,
                author, type, form.title(), form.body());
    }

    public boolean save(int author, long id, long revision, PostForm form, boolean publish) {
        Integer changes = jdbc.queryForObject("CALL sp_post_update(?, ?, ?, ?, ?, ?)", Integer.class,
                author, id, revision, form.title(), form.body(), publish);
        return Integer.valueOf(1).equals(changes);
    }

    // A null draft owner selects public posts only, never all users' drafts.
    public Optional<PostView> find(long id, Integer draftOwner) {
        return jdbc.query("CALL sp_post_get(?, ?)", POST, id, draftOwner).stream().findFirst();
    }

    public List<PostView> list(Integer draftOwner, int limit, long offset, String type, String search, String sort) {
        return jdbc.query("CALL sp_post_list(?, ?, ?, ?, ?, ?)", POST, draftOwner, limit, offset, type, search, sort);
    }

    public boolean updatePublished(int author, long id, long revision, PostForm form) {
        return jdbc.update("""
                UPDATE post SET title=?, body=?, updated_by=?, revision=revision+1
                WHERE post_id=? AND created_by=? AND status='PUBLISHED' AND revision=?
                """, form.title(), form.body(), author, id, author, revision) == 1;
    }

    public boolean archive(int actor, long id, long revision, boolean draft) {
        return Integer.valueOf(1).equals(jdbc.queryForObject("CALL sp_post_delete(?,?,?,?)",
                Integer.class, actor, id, revision, draft));
    }

    public void recordRemoval(int actor, long id, boolean draft) {
        jdbc.update("""
                INSERT INTO audit_log(table_name, action_type, record_id, changed_by, old_values, new_values)
                VALUES ('post','UPDATE',?,?,JSON_OBJECT('status',?),JSON_OBJECT('status','ARCHIVED','event',?))
                """, id, actor, draft ? "DRAFT" : "PUBLISHED", draft ? "Discarded draft" : "Removed post");
    }

    public void writeDetails(long id, int author, String type, PostForm form) {
        if (type.equals("build")) {
            jdbc.update("""
                INSERT INTO build(build_id, x_coord, y_coord, z_coord, date_built) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE x_coord=VALUES(x_coord), y_coord=VALUES(y_coord),
                    z_coord=VALUES(z_coord), date_built=VALUES(date_built)
                """, id, form.x(), form.y(), form.z(), form.dateBuilt());
        }
        jdbc.update("DELETE FROM post_tag WHERE post_id = ?", id);
        int order = 0;
        for (String name : form.labels()) {
            jdbc.update("""
                INSERT INTO tag(tag_type_id, name, created_by)
                SELECT tag_type_id, ?, ? FROM tag_type WHERE name = 'Community'
                ON DUPLICATE KEY UPDATE tag_id = tag.tag_id
                """, name, author);
            jdbc.update("""
                INSERT INTO post_tag(post_id, tag_id, sort_order, created_by)
                SELECT ?, t.tag_id, ?, ? FROM tag t JOIN tag_type tt USING(tag_type_id)
                WHERE t.name = ? AND tt.name = 'Community'
                ON DUPLICATE KEY UPDATE sort_order = VALUES(sort_order)
                """, id, order++, author, name);
        }
    }

    public record Label(String name, int uses) {}

    public List<Label> popular() {
        return jdbc.query("""
                SELECT t.name, COUNT(*) AS uses_count FROM tag t JOIN post_tag l USING(tag_id)
                JOIN post p USING(post_id) WHERE p.status = 'PUBLISHED'
                GROUP BY t.name ORDER BY uses_count DESC, t.name LIMIT 10
                """, (rs, i) -> new Label(rs.getString(1), rs.getInt(2)));
    }
}
