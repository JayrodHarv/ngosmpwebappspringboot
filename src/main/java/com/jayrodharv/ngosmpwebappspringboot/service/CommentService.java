package com.jayrodharv.ngosmpwebappspringboot.service;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import com.jayrodharv.ngosmpwebappspringboot.media.Attachment;
import com.jayrodharv.ngosmpwebappspringboot.pagination.PageRequest;
import java.time.LocalDateTime;
import java.util.*;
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
    private final MediaService media;

    public record Comment(long id, String body, int ownerId, String author, Long avatarId,
                          LocalDateTime created, boolean edited, String parentAuthor, int depth,
                          long likeCount, boolean liked, List<Attachment> files) {}
    public record Page(List<Comment> items, long number, long pages, boolean postLiked) {}

    @Transactional(readOnly = true)
    public Page page(PostView post, int requested, Integer viewer) {
        boolean postLiked = viewer != null && jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM content_like WHERE post_id=? AND user_id=?)", Boolean.class, post.id(), viewer);
        // Page by thread. Only fetch bodies and media for the selected roots and their descendants.
        record Link(long id, Long parent) {}
        var links = jdbc.query("""
                SELECT m.message_id, m.parent_message_id FROM post_comment pc JOIN message m USING(message_id)
                JOIN post p USING(post_id)
                WHERE pc.post_id=? AND p.status='PUBLISHED' AND m.message_type='COMMENT'
                ORDER BY m.message_id DESC
                """, (rs, row) -> new Link(rs.getLong(1), rs.getObject(2, Long.class)), post.id());
        Set<Long> ids = new HashSet<>();
        for (var link : links) ids.add(link.id());
        List<Long> roots = new ArrayList<>();
        Map<Long, List<Long>> children = new HashMap<>();
        for (var link : links) {
            if (!ids.contains(link.parent())) roots.add(link.id());
            else children.computeIfAbsent(link.parent(), key -> new ArrayList<>()).add(link.id());
        }
        int size = PageRequest.DEFAULT_SIZE;
        int pages = Math.max(1, Math.ceilDiv(roots.size(), size));
        int number = Math.clamp(requested, 1, pages);
        if (roots.isEmpty()) return new Page(List.of(), number, pages, postLiked);
        var depths = threadOrder(roots, children, number, size);
        return new Page(loadComments(post.id(), viewer, depths), number, pages, postLiked);
    }

    private Map<Long, Integer> threadOrder(List<Long> roots, Map<Long, List<Long>> children, int number, int size) {
        // Roots are newest first. Pushing siblings onto the stack puts replies in chronological order.
        record Node(long id, int depth) {}
        Deque<Node> stack = new ArrayDeque<>();
        roots.stream().skip((long) (number - 1) * size).limit(size).forEach(id -> stack.add(new Node(id, 0)));
        Map<Long, Integer> depths = new LinkedHashMap<>();
        while (!stack.isEmpty()) {
            var node = stack.pop();
            depths.put(node.id(), node.depth());
            for (long child : children.getOrDefault(node.id(), List.of())) stack.push(new Node(child, node.depth() + 1));
        }
        return depths;
    }

    private List<Comment> loadComments(long post, Integer viewer, Map<Long, Integer> depths) {
        var files = media.forComments(List.copyOf(depths.keySet()));
        var args = new ArrayList<Object>();
        args.add(viewer);
        args.add(post);
        args.addAll(depths.keySet());
        Map<Long, Comment> items = new HashMap<>();
        jdbc.query("""
                SELECT m.message_id, m.body, m.created_by, u.display_name, u.pfp_image_id,
                       m.created_at, m.updated_by IS NOT NULL AS edited, pu.display_name AS parent_author,
                       (SELECT COUNT(*) FROM comment_like WHERE message_id=m.message_id) AS likes,
                       EXISTS(SELECT 1 FROM comment_like WHERE message_id=m.message_id AND user_id=?) AS liked
                FROM post_comment pc JOIN message m USING (message_id)
                JOIN post p ON p.post_id=pc.post_id
                JOIN user u ON u.user_id=m.created_by
                LEFT JOIN post_comment link ON link.post_id=pc.post_id AND link.message_id=m.parent_message_id
                LEFT JOIN message parent ON parent.message_id=link.message_id AND parent.message_type='COMMENT'
                LEFT JOIN user pu ON pu.user_id=parent.created_by
                WHERE pc.post_id=? AND p.status='PUBLISHED' AND m.message_type='COMMENT'
                  AND m.message_id IN (%s)
                """.formatted(String.join(",", Collections.nCopies(depths.size(), "?"))), rs -> {
            long id = rs.getLong("message_id");
            items.put(id, new Comment(id, rs.getString("body"), rs.getInt("created_by"), rs.getString("display_name"),
                    rs.getObject("pfp_image_id", Long.class), rs.getObject("created_at", LocalDateTime.class),
                    rs.getBoolean("edited"), rs.getString("parent_author"), depths.get(id),
                    rs.getLong("likes"), rs.getBoolean("liked"), files.getOrDefault(id, List.of())));
        }, args.toArray());
        return depths.keySet().stream().map(items::get).toList();
    }

    @Transactional
    public long add(long post, int user, Long parent, String body, MediaService.Batch files) {
        lockPublished(post, user);
        if (parent != null) requireComment(post, parent, null);
        long id = jdbc.queryForObject("""
                INSERT INTO message(message_type, parent_message_id, body, created_by)
                VALUES ('COMMENT', ?, ?, ?) RETURNING message_id
                """, Long.class, parent, body, user);
        jdbc.update("INSERT INTO post_comment(message_id, post_id) VALUES (?, ?)", id, post);
        media.attachComment(id, user, files);
        log.info("Comment added postId={} commentId={} userId={}", post, id, user);
        return id;
    }

    public Set<Long> likedPosts(List<PostView> posts, Integer viewer) {
        if (viewer == null || posts.isEmpty()) return Set.of();
        List<Object> args = new ArrayList<>();
        args.add(viewer);
        posts.forEach(post -> args.add(post.id()));
        String ids = String.join(",", Collections.nCopies(posts.size(), "?"));
        return new HashSet<>(jdbc.queryForList(
                "SELECT post_id FROM content_like WHERE user_id=? AND post_id IN (" + ids + ")", Long.class, args.toArray()));
    }

    @Transactional
    public long like(long post, Long comment, int user, boolean liked) {
        lockPublished(post, user);
        if (comment == null) {
            jdbc.update(liked
                    ? "INSERT INTO content_like(post_id,user_id) VALUES (?,?) ON DUPLICATE KEY UPDATE user_id=VALUES(user_id)"
                    : "DELETE FROM content_like WHERE post_id=? AND user_id=?", post, user);
            return jdbc.queryForObject("SELECT like_count FROM post WHERE post_id=?", Long.class, post);
        } else {
            requireComment(post, comment, null);
            jdbc.update(liked
                    ? "INSERT INTO comment_like(message_id,user_id) VALUES (?,?) ON DUPLICATE KEY UPDATE user_id=VALUES(user_id)"
                    : "DELETE FROM comment_like WHERE message_id=? AND user_id=?", comment, user);
            return jdbc.queryForObject("SELECT COUNT(*) FROM comment_like WHERE message_id=?", Long.class, comment);
        }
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
