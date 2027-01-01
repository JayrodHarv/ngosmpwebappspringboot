package com.jayrodharv.ngosmpwebappspringboot.media;

import com.jayrodharv.ngosmpwebappspringboot.service.PostService;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Slf4j
public class MediaService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final Path root;

    public MediaService(JdbcTemplate jdbc, TransactionTemplate transactions, @Value("${app.upload.dir}") String dir) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    /** The caller supplies only IDs from the current authorized page. */
    public Map<Long, List<Attachment>> forPosts(List<Long> ids) {
        return attachments(ids, """
                SELECT pf.post_id, f.file_id, f.name, f.mime_type, f.size_bytes
                FROM post_file pf JOIN file f USING (file_id)
                WHERE pf.post_id IN (%s) AND NOT f.blocked
                ORDER BY pf.post_id, pf.role = 'COVER' DESC, pf.sort_order, pf.file_id
                """);
    }

    public Map<Long, List<Attachment>> forComments(List<Long> ids) {
        return attachments(ids, """
                SELECT mf.message_id, f.file_id, f.name, f.mime_type, f.size_bytes
                FROM message_file mf JOIN file f USING (file_id)
                WHERE mf.message_id IN (%s) AND NOT f.blocked
                ORDER BY mf.message_id, mf.sort_order
                """);
    }

    private Map<Long, List<Attachment>> attachments(List<Long> ids, String sql) {
        if (ids.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, List<Attachment>> result = new LinkedHashMap<>();
        jdbc.query(sql.formatted(placeholders), (RowCallbackHandler) rs -> {
            var item = new Attachment(rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5));
            result.computeIfAbsent(rs.getLong(1), key -> new ArrayList<>()).add(item);
        }, ids.toArray());
        return result;
    }

    private void requireEditor(long post, CustomUserDetails user, boolean lock) {
        String sql = """
                SELECT p.created_by, p.status, t.slug FROM post p JOIN post_type t USING(post_type_id)
                WHERE p.post_id=? AND p.status IN ('DRAFT','PUBLISHED')
                """;
        boolean allowed = jdbc.query(sql + (lock ? " FOR UPDATE" : ""), (rs, row) -> {
            int owner = rs.getInt("created_by");
            String type = rs.getString("slug");
            if ("PUBLISHED".equals(rs.getString("status"))) return PostService.canUpdatePublished(user, owner, type);
            return owner == user.getUserId() && user.hasPermission(Permission.POST_EDIT_OWN)
                    && (!type.equals("world") || user.hasPermission(Permission.WORLD_MANAGE));
        }, post).stream().anyMatch(Boolean::booleanValue);
        if (!allowed) {
            throw new ResponseStatusException(NOT_FOUND);
        }
    }

    public List<Attachment> add(long post, CustomUserDetails user, MultipartFile upload) {
        requireEditor(post, user, false);
        try (var batch = prepare(List.of(upload))) {
            var file = batch.files.getFirst();
            return transactions.execute(status -> attach(post, user, file.path(), file.info(), file.hash(), file.size()));
        }
    }

    private record Staged(Path path, MediaProbe info, String hash, long size) {}

    public static final class Batch implements AutoCloseable {
        private final List<Staged> files = new ArrayList<>();
        private final List<Path> paths = new ArrayList<>();

        @Override
        public void close() {
            for (Path path : paths) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException failure) {
                    log.warn("Unable to clean up staged upload", failure);
                }
            }
        }
    }

    // Validate the whole batch before taking any database locks.
    public Batch prepare(List<MultipartFile> uploads) {
        Batch batch = new Batch();
        try {
            for (var upload : uploads) batch.files.add(stage(upload, batch));
            return batch;
        } catch (RuntimeException failure) {
            batch.close();
            throw failure;
        }
    }

    private Staged stage(MultipartFile upload, Batch batch) {
        if (upload.isEmpty()) throw new ResponseStatusException(BAD_REQUEST);
        if (upload.getSize() > 50L * 1024 * 1024) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        try {
            Files.createDirectories(root);
            Path staging = Files.createTempFile(root, "incoming-", ".part");
            batch.paths.add(staging);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(upload.getInputStream(), digest)) {
                Files.copy(in, staging, StandardCopyOption.REPLACE_EXISTING);
            }
            return new Staged(staging, MediaProbe.inspect(staging), HexFormat.of().formatHex(digest.digest()), upload.getSize());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "Cannot process upload", failure);
        }
    }

    public void attachComment(long message, int owner, Batch batch) {
        int order = 0;
        Set<String> hashes = new HashSet<>();
        for (var file : batch.files) {
            if (!hashes.add(file.hash())) continue;
            long id = store(owner, file.path(), file.info(), file.hash(), file.size());
            jdbc.update("INSERT INTO message_file(message_id,file_id,sort_order) VALUES(?,?,?)", message, id, order++);
        }
    }

    private List<Attachment> attach(long post, CustomUserDetails user, Path staging, MediaProbe info, String hash, long size) {
        requireEditor(post, user, true);
        int owner = user.getUserId();
        var existing = attachmentIds(post);
        if (existing.size() >= 20) throw new ResponseStatusException(CONFLICT);
        long id = store(owner, staging, info, hash, size);
        if (existing.contains(id)) throw new ResponseStatusException(CONFLICT);
        jdbc.update("INSERT INTO post_file(post_id,file_id,role,sort_order,created_by) VALUES(?,?,?,?,?)",
                post, id, existing.isEmpty() ? "COVER" : "GALLERY", existing.size(), owner);
        log.info("Attached media postId={} fileId={} userId={}", post, id, owner);
        return items(post);
    }

    /** Store a normalized portrait in the same content-addressed library as post files. */
    @Transactional
    public long storePortrait(int owner, byte[] png) {
        try {
            Files.createDirectories(root);
            Path staging = Files.createTempFile(root, "portrait-", ".part");
            try {
                Files.write(staging, png);
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
                return store(owner, staging, new MediaProbe("image/png", "png", 256, 256, 0), hash, png.length);
            } finally {
                Files.deleteIfExists(staging);
            }
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "Cannot store portrait", failure);
        }
    }

    private long store(int owner, Path staging, MediaProbe info, String hash, long size) {
        String path = hash + "." + info.extension();
        // Shared files never disclose the name supplied by a different uploader.
        jdbc.update("""
                INSERT INTO file(name, file_type, hash, path, extension, mime_type, size_bytes, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE file_id=file_id
                """, (info.video() ? "Video-" : "Image-") + path.substring(0, 8) + "." + info.extension(),
                info.video() ? "VIDEO" : "IMAGE", hash, path, info.extension(), info.mime(), size, owner);
        long id = jdbc.queryForObject("SELECT file_id FROM file WHERE hash=? FOR UPDATE", Long.class, hash);
        if (info.video()) {
            jdbc.update("""
                    INSERT INTO video(video_id,width_px,height_px,duration_seconds) VALUES (?,?,?,?)
                    ON DUPLICATE KEY UPDATE video_id=video_id
                    """, id, info.width(), info.height(), info.seconds());
        } else {
            jdbc.update("""
                    INSERT INTO image(image_id,width_px,height_px) VALUES (?,?,?) ON DUPLICATE KEY UPDATE image_id=image_id
                    """, id, info.width(), info.height());
        }
        try {
            Path destination = root.resolve(path);
            if (!Files.exists(destination)) Files.move(staging, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "Unable to store media", failure);
        }
        return id;
    }

    private List<Long> attachmentIds(long post) {
        return jdbc.queryForList("""
                SELECT file_id FROM post_file WHERE post_id=?
                ORDER BY role='COVER' DESC, sort_order, file_id
                """, Long.class, post);
    }

    private List<Attachment> items(long post) {
        return forPosts(List.of(post)).getOrDefault(post, List.of());
    }

    @Transactional
    public List<Attachment> action(long post, long file, String action, CustomUserDetails user) {
        requireEditor(post, user, true);
        int owner = user.getUserId();
        List<Long> ids = attachmentIds(post);
        int from = ids.indexOf(file);
        if (from < 0) throw new ResponseStatusException(NOT_FOUND);
        ids.remove(from);
        switch (action) {
            case "remove" -> {
                jdbc.update("""
                        DELETE f FROM vote_option_file f JOIN vote_option o USING(option_id)
                        WHERE o.vote_id=? AND f.file_id=?
                        """, post, file);
                jdbc.update("DELETE FROM post_file WHERE post_id=? AND file_id=?", post, file);
            }
            case "cover" -> ids.add(0, file);
            case "left" -> ids.add(Math.max(0, from - 1), file);
            case "right" -> ids.add(Math.min(ids.size(), from + 1), file);
            default -> throw new ResponseStatusException(BAD_REQUEST);
        }
        // The first item is always the cover, including after removing the previous cover.
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("UPDATE post_file SET role=?, sort_order=? WHERE post_id=? AND file_id=?",
                    i == 0 ? "COVER" : "GALLERY", i, post, ids.get(i));
        }
        log.info("Media action={} postId={} fileId={} userId={}", action, post, file, owner);
        return items(post);
    }

    public record Download(FileSystemResource resource, String mime) {}

    public Download portrait(int player) {
        return jdbc.query("""
                SELECT f.path, f.mime_type FROM user u JOIN file f ON u.pfp_image_id=f.file_id
                WHERE u.user_id=? AND NOT f.blocked AND u.status='ACTIVE' AND f.mime_type IN ('image/png','image/jpeg','image/webp')
                  AND NOT EXISTS (SELECT 1 FROM system_user WHERE user_id=u.user_id)
                """, this::download, player).stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    public Download file(long post, long id, Integer user) {
        return jdbc.query("""
                SELECT f.path, f.mime_type FROM file f JOIN post_file pf USING(file_id) JOIN post p USING(post_id)
                WHERE pf.post_id=? AND pf.file_id=? AND NOT f.blocked AND (p.status='PUBLISHED' OR (p.status='DRAFT' AND p.created_by=?))
                """, this::download, post, id, user).stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    public Download preview(long id) {
        return jdbc.query("SELECT path,mime_type FROM file WHERE file_id=?", this::download, id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    public Download commentFile(long post, long message, long file) {
        return jdbc.query("""
                SELECT f.path, f.mime_type FROM file f JOIN message_file mf USING(file_id)
                JOIN message m USING(message_id) JOIN post_comment pc USING(message_id)
                JOIN post p USING(post_id)
                WHERE pc.post_id=? AND mf.message_id=? AND mf.file_id=? AND NOT f.blocked
                  AND p.status='PUBLISHED' AND m.message_type='COMMENT'
                """, this::download, post, message, file).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private Download download(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        Path path = root.resolve(rs.getString(1)).normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) throw new ResponseStatusException(NOT_FOUND);
        return new Download(new FileSystemResource(path), rs.getString(2));
    }
}
