package com.jayrodharv.ngosmpwebappspringboot.service;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.pagination.PageRequest;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class CommentService {
    private final JdbcTemplate jdbc;

    public record Comment(long id, String body, int ownerId, String author, Long avatarId,
                          LocalDateTime created, boolean edited, String parentAuthor, String excerpt) {}
    public record Page(List<Comment> items, long number, long pages) {}

    public Page page(PostView post, int requested) {
        int size = PageRequest.DEFAULT_SIZE;
        long pages = Math.max(1, Math.ceilDiv(post.commentCount(), size));
        long number = Math.clamp(requested, 1L, pages);
        // Limit quoted text to another public comment on this same post, never a direct message.
        var items = jdbc.query("""
                SELECT m.message_id, m.body, m.created_by, u.display_name, u.pfp_image_id,
                       m.created_at, m.updated_by IS NOT NULL AS edited, pu.display_name AS parent_author,
                       LEFT(parent.body, 120) AS excerpt
                FROM post_comment pc JOIN message m USING (message_id)
                JOIN post p ON p.post_id=pc.post_id
                JOIN user u ON u.user_id=m.created_by
                LEFT JOIN post_comment link ON link.post_id=pc.post_id AND link.message_id=m.parent_message_id
                LEFT JOIN message parent ON parent.message_id=link.message_id AND parent.message_type='COMMENT'
                LEFT JOIN user pu ON pu.user_id=parent.created_by
                WHERE pc.post_id=? AND p.status='PUBLISHED' AND m.message_type='COMMENT'
                ORDER BY m.message_id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new Comment(rs.getLong("message_id"), rs.getString("body"),
                rs.getInt("created_by"), rs.getString("display_name"), rs.getObject("pfp_image_id", Long.class),
                rs.getTimestamp("created_at").toLocalDateTime(), rs.getBoolean("edited"),
                rs.getString("parent_author"), rs.getString("excerpt")), post.id(), size, (number - 1) * size);
        return new Page(items, number, pages);
    }

    @Transactional
    public long add(long post, int user, Long parent, String body) {
        lockPublished(post, user);
        if (parent != null) requireComment(post, parent, null);
        long id = jdbc.queryForObject("""
                INSERT INTO message(message_type, parent_message_id, body, created_by)
                VALUES ('COMMENT', ?, ?, ?) RETURNING message_id
                """, Long.class, parent, body, user);
        jdbc.update("INSERT INTO post_comment(message_id, post_id) VALUES (?, ?)", id, post);
        log.info("Comment added postId={} commentId={} userId={}", post, id, user);
        return id;
    }

    @Transactional
    public void edit(long post, long id, int user, String body) {
        lockPublished(post, user);
        requireComment(post, id, user);
        jdbc.update("UPDATE message SET body=?, updated_by=? WHERE message_id=?", body, user, id);
        log.info("Comment edited postId={} commentId={} userId={}", post, id, user);
    }

    @Transactional
    public void delete(long post, long id, int user) {
        lockPublished(post, user);
        requireComment(post, id, user);
        // Foreign keys remove the post link and detach replies without deleting them.
        jdbc.update("DELETE FROM message WHERE message_id=?", id);
        log.info("Comment deleted postId={} commentId={} userId={}", post, id, user);
    }

    private void lockPublished(long post, int user) {
        if (jdbc.queryForList("""
                SELECT p.post_id FROM post p JOIN user u ON u.user_id=?
                WHERE p.post_id=? AND p.status='PUBLISHED' AND u.status='ACTIVE' FOR UPDATE
                """, Long.class, user, post).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private void requireComment(long post, long id, Integer owner) {
        if (jdbc.queryForList("""
                SELECT m.message_id FROM post_comment pc JOIN message m USING (message_id)
                WHERE pc.post_id=? AND m.message_id=? AND m.message_type='COMMENT'
                  AND (? IS NULL OR m.created_by=?) FOR UPDATE
                """, Long.class, post, id, owner, owner).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
