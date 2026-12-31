#!/usr/bin/env bash
# Local operator tool only. Never put database credentials or a signup secret in the website.
set -euo pipefail
container=${NGO_DB_CONTAINER:-ngo-posts-mariadb-1}

db() {
    docker exec -i "$container" sh -c '
        if [ -n "$MARIADB_PASSWORD_FILE" ]; then
            MARIADB_PASSWORD=$(cat "$MARIADB_PASSWORD_FILE") || exit 1
        fi
        export MYSQL_PWD="$MARIADB_PASSWORD"
        exec mariadb --no-defaults --batch --skip-column-names --default-character-set=utf8mb4 \
            -u "$MARIADB_USER" "$MARIADB_DATABASE"
    '
}

if [[ ${1:-} == --list ]]; then
    db <<'SQL'
SELECT u.user_id, u.display_name, u.status, COALESCE(GROUP_CONCAT(r.name ORDER BY r.name), '-')
FROM user u LEFT JOIN user_role ur USING(user_id) LEFT JOIN role r USING(role_id)
WHERE u.user_id NOT IN (SELECT user_id FROM system_user)
GROUP BY u.user_id, u.display_name, u.status ORDER BY u.user_id;
SQL
    exit 0
fi
id=${1:-}
if [[ ! $id =~ ^[1-9][0-9]{0,9}$ ]]; then
    printf 'Usage: %s --list | PLAYER_ID\n' "$0" >&2
    exit 2
fi
name=$(db <<SQL
SELECT display_name FROM user WHERE user_id=$id AND status='ACTIVE'
AND user_id NOT IN (SELECT user_id FROM system_user);
SQL
)
[[ -n $name ]] || { printf 'No active player with that ID.\n' >&2; exit 1; }
printf 'Grant full ADMIN access to %s (#%s) on %s? Type ADMIN to confirm: ' "$name" "$id" "$container"
read -r confirm
[[ $confirm == ADMIN ]] || { printf 'Cancelled.\n'; exit 1; }
result=$(db <<SQL
START TRANSACTION;
SELECT system_user_id INTO @actor FROM system_config WHERE system_config_id=1 FOR UPDATE;
INSERT INTO user_role(user_id, role_id, created_by)
SELECT u.user_id, r.role_id, @actor FROM user u CROSS JOIN role r
WHERE u.user_id=$id AND u.status='ACTIVE' AND r.name='ADMIN'
AND u.user_id NOT IN (SELECT user_id FROM system_user)
AND NOT EXISTS (SELECT 1 FROM user_role ur WHERE ur.user_id=u.user_id AND ur.role_id=r.role_id);
SET @added=ROW_COUNT();
INSERT INTO audit_log(table_name,action_type,record_id,changed_by,new_values)
SELECT 'user_role','INSERT',$id,@actor,JSON_OBJECT('event','Local operator granted ADMIN') WHERE @added=1;
COMMIT;
SELECT COUNT(*) FROM user_role ur JOIN role r USING(role_id) JOIN user u USING(user_id)
WHERE u.user_id=$id AND r.name='ADMIN' AND u.status='ACTIVE';
SQL
)
[[ $result == 1 ]] || { printf 'Could not verify ADMIN membership.\n' >&2; exit 1; }
printf 'Verified ADMIN for player #%s. Open /admin. Individual permission denials still apply.\n' "$id"
