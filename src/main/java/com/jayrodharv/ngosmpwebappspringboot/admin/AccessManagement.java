package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static com.jayrodharv.ngosmpwebappspringboot.admin.AdminQueries.admin;
import static com.jayrodharv.ngosmpwebappspringboot.model.Permission.*;

@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class AccessManagement {
    private final JdbcTemplate jdbc;
    private final AdminQueries queries;
    private final UserService users;

    public enum Effect { INHERIT, GRANT, DENY }
    public enum Status { ACTIVE, LOCKED }
    public enum Action { add, remove }

    // Serialize infrequent staff changes and recheck the actor after waiting for the lock.
    private CustomUserDetails authorize(CustomUserDetails session, Permission... required) {
        jdbc.queryForObject("SELECT system_user_id FROM system_config WHERE system_config_id=1 FOR UPDATE", Integer.class);
        var actor = users.refresh(session);
        require(actor.hasPermission(ADMIN_DASHBOARD));
        for (var permission : required) require(actor.hasPermission(permission));
        return actor;
    }

    private void require(boolean allowed) {
        if (!allowed) throw new AccessDeniedException("Not permitted to change this access");
    }

    private void checkPlayer(CustomUserDetails actor, int id) {
        queries.player(id);
        require(actor.getUserId() != id && (admin(actor) || !queries.staff(id)));
    }

    public int saveRole(CustomUserDetails session, Integer id, String name, String description, String color) {
        var actor = authorize(session, ROLE_VIEW, id == null ? ROLE_CREATE : ROLE_EDIT);
        int by = actor.getUserId();
        if (id != null) require(queries.manageable(actor, queries.role(id)));
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9 _-]{0,49}") || description.length() > 255
                || !color.matches("#[0-9a-fA-F]{6}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (id == null) {
            int created = jdbc.queryForObject("""
                    INSERT INTO role(name,description,color_hex,created_by,updated_by) VALUES (?,?,?,?,?) RETURNING role_id
                    """, Integer.class, name, description, color, by, by);
            audit(actor, "role", created, "INSERT", "Created role " + name);
            return created;
        }
        jdbc.update("UPDATE role SET name=?,description=?,color_hex=?,updated_by=? WHERE role_id=?",
                name, description, color, by, id);
        audit(actor, "role", id, "UPDATE", "Updated role " + name);
        return id;
    }

    public boolean deleteRole(CustomUserDetails session, int id) {
        var actor = authorize(session, ROLE_VIEW, ROLE_DELETE);
        var role = queries.role(id);
        require(queries.manageable(actor, role));
        if (role.members() > 0) return false;
        jdbc.update("DELETE FROM role WHERE role_id=?", id);
        audit(actor, "role", id, "DELETE", "Deleted role " + role.name());
        return true;
    }

    public void membership(CustomUserDetails session, int id, int roleId, Action action) {
        var actor = authorize(session, USER_LIST_VIEW, ROLE_VIEW, ROLE_ASSIGN);
        checkPlayer(actor, id);
        var role = queries.role(roleId);
        require(admin(actor) || queries.manageable(actor, role));
        if (action == Action.add) {
            jdbc.update("INSERT INTO user_role(user_id,role_id,created_by) VALUES (?,?,?)", id, roleId, actor.getUserId());
        } else {
            jdbc.update("DELETE FROM user_role WHERE user_id=? AND role_id=?", id, roleId);
        }
        audit(actor, "user_role", id, action == Action.add ? "INSERT" : "DELETE", action + " role " + role.name());
    }

    public void rolePermission(CustomUserDetails session, int id, Permission permission, Action action) {
        var actor = authorize(session, ROLE_VIEW, PERMISSION_VIEW, PERMISSION_ASSIGN);
        require(queries.manageable(actor, queries.role(id)) && queries.delegable(actor).contains(permission.name()));
        int key = permissionId(permission);
        if (action == Action.add) {
            jdbc.update("INSERT INTO role_permission(role_id,permission_id,created_by) VALUES (?,?,?)", id, key, actor.getUserId());
        } else {
            jdbc.update("DELETE FROM role_permission WHERE role_id=? AND permission_id=?", id, key);
        }
        audit(actor, "role_permission", id, action == Action.add ? "INSERT" : "DELETE", action + " " + permission);
    }

    public void override(CustomUserDetails session, int id, Permission permission, Effect effect) {
        var actor = authorize(session, USER_LIST_VIEW, PERMISSION_VIEW, PERMISSION_ASSIGN);
        checkPlayer(actor, id);
        require(queries.delegable(actor).contains(permission.name()));
        int key = permissionId(permission);
        if (effect == Effect.INHERIT) {
            jdbc.update("DELETE FROM user_permission WHERE user_id=? AND permission_id=?", id, key);
        } else {
            jdbc.update("""
                    INSERT INTO user_permission(user_id,permission_id,effect,created_by) VALUES (?,?,?,?)
                    ON DUPLICATE KEY UPDATE effect=VALUES(effect), created_by=VALUES(created_by), created_at=CURRENT_TIMESTAMP
                    """, id, key, effect.name(), actor.getUserId());
        }
        audit(actor, "user_permission", id, effect == Effect.INHERIT ? "DELETE" : "UPDATE", effect + " " + permission);
    }

    public void status(CustomUserDetails session, int id, Status status) {
        var actor = authorize(session, USER_LIST_VIEW, USER_LOCK);
        checkPlayer(actor, id);
        require(!queries.player(id).status().equals("INACTIVE"));
        jdbc.update("UPDATE user SET status=?, updated_by=? WHERE user_id=?", status.name(), actor.getUserId(), id);
        audit(actor, "user", id, "UPDATE", "Account " + status);
    }

    private int permissionId(Permission permission) {
        return jdbc.queryForObject("SELECT permission_id FROM permission WHERE name=?", Integer.class, permission.name());
    }

    private void audit(CustomUserDetails actor, String table, int id, String action, String event) {
        jdbc.update("""
                INSERT INTO audit_log(table_name,action_type,record_id,changed_by,new_values)
                VALUES (?,?,?,?,JSON_OBJECT('event',?))
                """, table, action, id, actor.getUserId(), event);
        log.info("Access change actorId={} table={} recordId={} action={}", actor.getUserId(), table, id, action);
    }
}
