package com.jayrodharv.ngosmpwebappspringboot.dao;

import java.util.List;
import java.util.Optional;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostTag;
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
            rs.getInt("created_by"), PostTag.parse(rs.getString("tags")), rs.getObject("x_coord", Integer.class),
            rs.getObject("y_coord", Integer.class), rs.getObject("z_coord", Integer.class),
            rs.getObject("date_built", java.time.LocalDate.class), rs.getObject("world_id",Long.class),
            rs.getString("world_title"), rs.getString("world_color"), rs.getObject("event_date",java.time.LocalDateTime.class),
            rs.getString("timeline_color"), rs.getBoolean("system_author"));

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

    public List<PostView> list(Integer draftOwner, int limit, long offset, String type, String search, String sort, Long world) {
        return jdbc.query("CALL sp_post_list(?, ?, ?, ?, ?, ?, ?)", POST, draftOwner, limit, offset, type, search, sort, world);
    }

    public boolean updatePublished(int editor, PostView post, long revision, PostForm form) {
        return jdbc.update("""
                UPDATE post p JOIN post_type t USING(post_type_id)
                SET p.title=?, p.body=?, p.updated_by=?, p.revision=p.revision+1
                WHERE p.post_id=? AND p.created_by=? AND t.slug=?
                AND p.status='PUBLISHED' AND p.revision=?
                """, form.title(), form.body(), editor, post.id(), post.ownerId(), post.type(), revision) == 1;
    }

    public boolean updateVoteEvent(PostView post, int editor, long revision, java.time.LocalDateTime eventDate) {
        return jdbc.update("""
                UPDATE post p JOIN post_type t USING(post_type_id)
                SET p.event_date=?, p.updated_by=?, p.revision=p.revision+1
                WHERE p.post_id=? AND p.created_by=? AND t.slug='vote'
                AND p.status='PUBLISHED' AND p.revision=?
                """,eventDate,editor,post.id(),post.ownerId(),revision)==1;
    }

    public boolean archive(int actor, long id, long revision, boolean draft) {
        return Integer.valueOf(1).equals(jdbc.queryForObject("CALL sp_post_delete(?,?,?,?)",
                Integer.class, actor, id, revision, draft));
    }

    public void recordRemoval(int actor, long id, boolean draft) {
        jdbc.update("UPDATE post_color SET world_id=NULL WHERE world_id=?",id);
        releaseUnusedTags(tagIds(id));
        jdbc.update("""
                INSERT INTO audit_log(table_name, action_type, record_id, changed_by, old_values, new_values)
                VALUES ('post','UPDATE',?,?,JSON_OBJECT('status',?),JSON_OBJECT('status','ARCHIVED','event',?))
                """, id, actor, draft ? "DRAFT" : "PUBLISHED", draft ? "Discarded draft" : "Removed post");
    }

    public List<String> availableColors() {
        return jdbc.queryForList("SELECT hex FROM post_color WHERE world_id IS NULL AND tag_id IS NULL ORDER BY hex", String.class);
    }

    public static class ColorUnavailable extends RuntimeException {
        public final String field;

        ColorUnavailable(String field, String message) {
            super(message);
            this.field = field;
        }
    }

    private List<Long> tagIds(long id) {
        return jdbc.queryForList("SELECT tag_id FROM post_tag WHERE post_id=?",Long.class,id);
    }

    private void releaseUnusedTags(List<Long> previous) {
        for (long tag : previous) {
            jdbc.update("""
                    UPDATE post_color SET tag_id=NULL WHERE tag_id=? AND NOT EXISTS (
                      SELECT 1 FROM post_tag pt JOIN post p USING(post_id)
                      WHERE pt.tag_id=? AND p.status IN ('PUBLISHED','DRAFT'))
                    """,tag,tag);
        }
    }

    private void worldColor(long id, String color) {
        if (color == null) {
            if (!jdbc.queryForList("""
                    SELECT p.post_id FROM post p LEFT JOIN post_color c ON c.world_id=p.post_id
                    WHERE p.post_id=? AND p.status='PUBLISHED' AND c.hex IS NULL
                    """,Long.class,id).isEmpty()) {
                throw new ColorUnavailable("color","Choose a timeline color before publishing.");
            }
            return;
        }
        jdbc.update("UPDATE post_color SET world_id=NULL WHERE world_id=?",id);
        if (jdbc.update("UPDATE post_color SET world_id=? WHERE hex=? AND world_id IS NULL AND tag_id IS NULL",id,color)!=1) {
            throw new ColorUnavailable("color","That color is unavailable. Choose another timeline color.");
        }
    }

    private void tagColor(long tag, String name, String color) {
        // A shared tag keeps its original color, even when a different author uses it.
        if (!jdbc.queryForList("SELECT hex FROM post_color WHERE tag_id=? FOR UPDATE",String.class,tag).isEmpty()) return;
        // Legacy comma-separated submissions have no picker. Claim a free slot in stable order.
        int updated = color == null
                ? jdbc.update("UPDATE post_color SET tag_id=? WHERE tag_id IS NULL AND world_id IS NULL ORDER BY CRC32(hex),hex LIMIT 1",tag)
                : jdbc.update("UPDATE post_color SET tag_id=? WHERE hex=? AND world_id IS NULL AND tag_id IS NULL",tag,color);
        if (updated!=1) throw new ColorUnavailable("tags","Choose an available color for “"+name+"”.");
    }

    public void writeDetails(long id, int author, String type, PostForm form) {
        if (type.equals("world")) {
            worldColor(id,form.color());
            jdbc.update("DELETE FROM world_period WHERE world_id=?",id);
            for (var period : form.periods()) {
                if (period.start()!=null) jdbc.update("INSERT INTO world_period VALUES (?,?,?,?,?)",
                        id,period.start(),period.end(),period.estimatedStart(),period.estimatedEnd());
            }
        } else {
            if (form.worldId()!=null && jdbc.queryForList("""
                    SELECT p.post_id FROM post p JOIN post_type t USING(post_type_id)
                    WHERE post_id=? AND status='PUBLISHED' AND t.slug='world' LOCK IN SHARE MODE
                    """, Long.class,form.worldId()).isEmpty()) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"World unavailable");
            }
        }
        jdbc.update("UPDATE post SET world_id=?,event_date=? WHERE post_id=?",
                type.equals("world") ? null : form.worldId(), form.eventDate(),id);
        if (type.equals("build")) {
            jdbc.update("""
                INSERT INTO build(build_id, x_coord, y_coord, z_coord, date_built) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE x_coord=VALUES(x_coord), y_coord=VALUES(y_coord),
                    z_coord=VALUES(z_coord), date_built=VALUES(date_built)
                """, id, form.x(), form.y(), form.z(), form.dateBuilt());
        }
        var previous = tagIds(id);
        jdbc.update("DELETE FROM post_tag WHERE post_id = ?", id);
        String[] colors = form.tagColors()==null ? null : form.tagColors().split(",",-1);
        int order = 0;
        for (String name : form.labels()) {
            jdbc.update("""
                INSERT INTO tag(tag_type_id, name, created_by)
                SELECT tag_type_id, ?, ? FROM tag_type WHERE name = 'Community'
                ON DUPLICATE KEY UPDATE tag_id = tag.tag_id
                """, name, author);
            long tag = jdbc.queryForObject("""
                SELECT t.tag_id FROM tag t JOIN tag_type tt USING(tag_type_id)
                WHERE t.name = ? AND tt.name = 'Community'
                """,Long.class,name);
            String choice = colors == null ? null : (order < colors.length ? colors[order] : "");
            tagColor(tag,name,choice);
            previous.remove(Long.valueOf(tag));
            jdbc.update("""
                INSERT INTO post_tag(post_id,tag_id,sort_order,created_by) VALUES(?,?,?,?)
                ON DUPLICATE KEY UPDATE sort_order = VALUES(sort_order)
                """, id, tag, order++, author);
        }
        releaseUnusedTags(previous);
    }

    public List<PostTag> availableTags(int owner) {
        return jdbc.query("""
                SELECT t.tag_id, t.name,c.hex FROM tag t JOIN tag_type tt USING(tag_type_id)
                LEFT JOIN post_color c ON c.tag_id=t.tag_id
                WHERE tt.name='Community' AND EXISTS (
                    SELECT 1 FROM post_tag pt JOIN post p USING(post_id)
                    WHERE pt.tag_id=t.tag_id AND (p.status='PUBLISHED' OR (p.status='DRAFT' AND p.created_by=?))
                ) ORDER BY t.name
                """, (rs,i) -> new PostTag(rs.getLong(1), rs.getString(2),rs.getString(3)), owner);
    }

    public record Label(PostTag tag, int uses) {}

    public List<Label> popular() {
        return jdbc.query("""
                SELECT t.tag_id, t.name, c.hex, COUNT(*) AS uses_count FROM tag t JOIN post_tag l USING(tag_id)
                LEFT JOIN post_color c ON c.tag_id=t.tag_id
                JOIN post p USING(post_id) WHERE p.status = 'PUBLISHED'
                GROUP BY t.tag_id, t.name,c.hex ORDER BY uses_count DESC, t.name LIMIT 10
                """, (rs, i) -> new Label(new PostTag(rs.getLong(1), rs.getString(2),rs.getString(3)), rs.getInt(4)));
    }
}
