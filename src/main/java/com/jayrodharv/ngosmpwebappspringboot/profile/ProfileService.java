package com.jayrodharv.ngosmpwebappspringboot.profile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ProfileService {
    private final JdbcTemplate jdbc;
    private final MediaService media;

    public record Player(int id, String displayName, String minecraftName, String bio, int banner,
                         Long avatarId, LocalDate joined) {}
    public record RecentPost(long id, String title, LocalDateTime published) {}

    public Player player(int id) {
        return jdbc.query("""
                SELECT user_id, display_name, minecraft_name, bio, profile_banner, pfp_image_id, created_at
                FROM user u WHERE u.user_id=? AND u.status='ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM system_user WHERE user_id=u.user_id)
                """, (rs, row) -> new Player(id, rs.getString("display_name"), rs.getString("minecraft_name"),
                rs.getString("bio"), rs.getInt("profile_banner"), rs.getObject("pfp_image_id", Long.class),
                rs.getDate("created_at").toLocalDate()), id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public List<RecentPost> recentPosts(int id) {
        return jdbc.query("""
                SELECT post_id, title, published_at FROM post WHERE created_by=? AND status='PUBLISHED'
                ORDER BY published_at DESC, post_id DESC LIMIT 6
                """, (rs, row) -> new RecentPost(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDateTime.class)), id);
    }

    @Transactional
    public void updatePicture(int owner, byte[] portrait) {
        Long photo = portrait == null ? null : media.storePortrait(owner, portrait);
        int rows = jdbc.update("""
                UPDATE user u SET pfp_image_id=?, updated_by=?
                WHERE u.user_id=? AND u.status='ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM system_user WHERE user_id=u.user_id)
                """, photo, owner, owner);
        if (rows == 0) player(owner);
    }

    @Transactional
    public void update(int owner, ProfileForm form, byte[] portrait) {
        Long photo = portrait == null ? null : media.storePortrait(owner, portrait);
        // Preserve the current picture when editing only text, including across tabs.
        int rows = jdbc.update("""
                UPDATE user u SET display_name=?, minecraft_name=?, bio=?, profile_banner=?, updated_by=?,
                    pfp_image_id=CASE WHEN ? THEN NULL ELSE COALESCE(?, pfp_image_id) END
                WHERE u.user_id=? AND u.status='ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM system_user WHERE user_id=u.user_id)
                """, form.displayName(), form.minecraftName(), form.bio(), form.banner(), owner,
                form.removePicture(), photo, owner);
        if (rows == 0) player(owner); // Some drivers report zero on an unchanged profile.
    }
}
