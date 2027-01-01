package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
@RequiredArgsConstructor
public class AdminQueries {
    private final JdbcTemplate jdbc;
    private static final Set<String> BUILT_INS = Set.of("ADMIN", "USER", "MODERATOR");

    public record Role(int id, String name, String description, String color, int members, int grants) {
        public boolean builtIn() { return BUILT_INS.contains(name); }
    }
    public record Player(int id, String name, String status, String roles) {}
    public record Rule(String name, String description, boolean inherited, String effect, boolean allowed) {}

    public Map<String, Object> overview() {
        return jdbc.queryForMap("""
                SELECT (SELECT COUNT(*) FROM user WHERE user_id NOT IN (SELECT user_id FROM system_user)) players,
                       (SELECT COUNT(*) FROM user WHERE status='LOCKED') locked,
                       (SELECT COUNT(*) FROM post WHERE status='PUBLISHED') published,
                       (SELECT COUNT(*) FROM post WHERE status='DRAFT') drafts,
                       (SELECT COUNT(*) FROM message m JOIN post_comment pc USING(message_id)
                        JOIN post p USING(post_id) WHERE m.message_type='COMMENT' AND p.status='PUBLISHED') comments,
                       (SELECT COUNT(*) FROM file) files,
                       (SELECT ROUND(COALESCE(SUM(size_bytes),0)/1048576,1) FROM file) mib,
                       (SELECT COUNT(*) FROM role) roles,
                       (SELECT COUNT(*) FROM permission) permissions
                """);
    }

    public List<Map<String, Object>> recentPosts() {
        return jdbc.queryForList("""
                SELECT p.post_id, p.title, u.display_name FROM post p JOIN user u ON u.user_id=p.created_by
                WHERE p.status='PUBLISHED' ORDER BY p.published_at DESC, p.post_id DESC LIMIT 8
                """);
    }

    public List<Map<String, Object>> activity() {
        return jdbc.queryForList("""
                SELECT a.changed_at, u.display_name, a.table_name, a.record_id,
                       JSON_VALUE(a.new_values, '$.event') AS event
                FROM audit_log a JOIN user u ON u.user_id=a.changed_by
                WHERE JSON_VALUE(a.new_values, '$.event') IS NOT NULL ORDER BY a.audit_id DESC LIMIT 20
                """);
    }

    public List<Role> roles() {
        return jdbc.query("""
                SELECT r.role_id, r.name, r.description, r.color_hex,
                    (SELECT COUNT(*) FROM user_role ur WHERE ur.role_id=r.role_id),
                    (SELECT COUNT(*) FROM role_permission rp WHERE rp.role_id=r.role_id)
                FROM role r ORDER BY r.name
                """, (rs, row) -> new Role(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getInt(5), rs.getInt(6)));
    }

    public Role role(int id) {
        return roles().stream().filter(r -> r.id() == id).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public List<Integer> memberships(int id) {
        return jdbc.queryForList("SELECT role_id FROM user_role WHERE user_id=?", Integer.class, id);
    }

    private static final String PLAYERS = """
            SELECT u.user_id, u.display_name, u.status,
                (SELECT GROUP_CONCAT(r.name ORDER BY r.name SEPARATOR ', ')
                 FROM user_role ur JOIN role r USING(role_id) WHERE ur.user_id=u.user_id) AS roles
            FROM user u WHERE u.user_id NOT IN (SELECT user_id FROM system_user)
            """;

    public List<Player> players(String search, int page) {
        return jdbc.query(PLAYERS + " AND LOCATE(?,u.display_name)>0 ORDER BY u.user_id DESC LIMIT 26 OFFSET ?",
                this::playerRow, search, (page - 1L) * 25);
    }

    public Player player(int id) {
        return jdbc.query(PLAYERS + " AND u.user_id=?", this::playerRow, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Player playerRow(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Player(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4));
    }

    public List<Rule> rules(Integer player, Integer role) {
        return jdbc.query("""
                SELECT p.name, p.description, EXISTS (
                    SELECT 1 FROM role r WHERE r.name='ADMIN'
                    AND (r.role_id=? OR r.role_id IN (SELECT role_id FROM user_role WHERE user_id=?))
                ) AS admin_access, EXISTS (
                    SELECT 1 FROM role_permission rp WHERE rp.permission_id=p.permission_id
                    AND (rp.role_id=? OR rp.role_id IN (SELECT role_id FROM user_role WHERE user_id=?))
                ) AS inherited, COALESCE(up.effect,'INHERIT') AS effect
                FROM permission p LEFT JOIN user_permission up ON up.permission_id=p.permission_id AND up.user_id=?
                ORDER BY p.name
                """, (rs, row) -> {
            boolean admin = rs.getBoolean("admin_access");
            boolean inherited = admin || rs.getBoolean("inherited");
            String effect = rs.getString("effect");
            return new Rule(rs.getString("name"), rs.getString("description"), inherited, effect,
                    admin || effect.equals("GRANT") || (effect.equals("INHERIT") && inherited));
        }, role, player, role, player, player);
    }

    private static final String STAFF_IDS = """
            SELECT ur.user_id FROM user_role ur JOIN role r USING(role_id)
            LEFT JOIN role_permission rp USING(role_id) LEFT JOIN permission p USING(permission_id)
            WHERE r.name IN ('ADMIN','MODERATOR') OR p.name='ADMIN_DASHBOARD'
            UNION SELECT up.user_id FROM user_permission up JOIN permission p USING(permission_id)
            WHERE p.name='ADMIN_DASHBOARD' AND up.effect='GRANT'
            """;

    public boolean staff(int id) {
        return jdbc.queryForObject("SELECT ? IN (" + STAFF_IDS + ")", Boolean.class, id);
    }

    public static boolean admin(CustomUserDetails user) {
        return user.getRoles().stream().anyMatch(role -> role.name().equals("ADMIN"));
    }

    // Non-admin staff may delegate only ordinary community capabilities they possess.
    public Set<String> delegable(CustomUserDetails actor) {
        if (admin(actor)) return Set.copyOf(jdbc.queryForList("SELECT name FROM permission", String.class));
        return jdbc.queryForList("""
                SELECT p.name FROM permission p JOIN role_permission rp USING(permission_id)
                JOIN role r USING(role_id) WHERE r.name='USER'
                """, String.class).stream().filter(name -> actor.hasPermission(Permission.valueOf(name)))
                .collect(java.util.stream.Collectors.toSet());
    }

    /** A moderator cannot change a staff member indirectly by editing a shared role. */
    public Set<Integer> communityRoles(CustomUserDetails actor) {
        var allowed = delegable(actor);
        var restricted = new java.util.HashSet<>(jdbc.queryForList(
                "SELECT role_id FROM user_role WHERE user_id IN (" + STAFF_IDS + ")", Integer.class));
        jdbc.query("SELECT role_id, name FROM role_permission JOIN permission USING(permission_id)",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    if (!allowed.contains(rs.getString("name"))) restricted.add(rs.getInt("role_id"));
                });
        return roles().stream().filter(r -> !r.builtIn() && !restricted.contains(r.id()))
                .map(Role::id).collect(java.util.stream.Collectors.toSet());
    }

    public boolean manageable(CustomUserDetails actor, Role role) {
        return !role.builtIn() && (admin(actor) || communityRoles(actor).contains(role.id()));
    }
}
