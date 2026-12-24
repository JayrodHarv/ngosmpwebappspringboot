#!/usr/bin/env bash
# Run the integration suite on an isolated MariaDB instance, never the app DB.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p target
work=$(mktemp -d "$PWD/target/ngo.XXXXXXXX")
export TMPDIR="$work" LOG_PATH="$work/logs" MYSQL_HISTFILE=/dev/null
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:-UsePerfData -Djava.io.tmpdir=$work"
server_pid=''
cleanup() {
    if [[ -n $server_pid ]]; then
        kill "$server_pid" 2>/dev/null || true
        wait "$server_pid" || true
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT

NGO_TEST_PORT=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
NGO_TEST_PASSWORD=$(python3 -c 'import secrets; print(secrets.token_hex(24))')
export NGO_TEST_PORT NGO_TEST_PASSWORD
mariadb-install-db --no-defaults --datadir="$work/data" --tmpdir="$work" --skip-test-db >/dev/null
mariadbd --no-defaults --datadir="$work/data" --socket="$work/db.sock" --pid-file="$work/db.pid" \
    --tmpdir="$work" --secure-file-priv="$work" --bind-address=127.0.0.1 --port="$NGO_TEST_PORT" \
    --skip-name-resolve --skip-log-bin --log-error="$work/mariadb.log" &
server_pid=$!
ready=false
for _ in {1..100}; do
    if mariadb --no-defaults --socket="$work/db.sock" -e "SELECT 1" >/dev/null 2>&1; then
        ready=true
        break
    fi
    kill -0 "$server_pid" 2>/dev/null || break
    sleep 0.1
done
if [[ $ready != true ]]; then
    echo "Test MariaDB exited or did not become ready within 10 seconds." >&2
    if [[ -f $work/mariadb.log ]]; then tail -n 20 "$work/mariadb.log" >&2; fi
    exit 1
fi
# Only the Unix socket of the server just started can receive setup SQL.
printf "%s\n" "CREATE DATABASE ngo_test;" \
    "CREATE USER 'ngo'@'127.0.0.1' IDENTIFIED BY '$NGO_TEST_PASSWORD';" \
    "GRANT ALL ON ngo_test.* TO 'ngo'@'127.0.0.1';" | mariadb --no-defaults --socket="$work/db.sock"

# Compile a fresh snapshot. IDE-generated class files in target/classes can
# contain Lombok errors even when Maven considers them up to date.
cp -R pom.xml src "$work/"
result=0
mvn -f "$work/pom.xml" -Dmaven.repo.local="$PWD/target/portal-maven" test || result=$?
if [[ -d $work/target/surefire-reports ]]; then
    cp -R "$work/target/surefire-reports" target/
fi
exit "$result"
