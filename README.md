# SMP Portal on Debian / CasaOS

Use SSH and Docker Compose for this stack. CasaOS can keep managing your other apps. Avoid importing a second copy in CasaOS: this deployment builds from source, merges Compose files and mounts local secrets. **Use `./scripts/portal` for production**. Plain `docker compose up` loads development settings and exposes the database.

## 1. Install on the server

These steps assume a fresh installation. Existing Docker volumes, local uploads and accounts are not imported. If migrating, back up the original database and matching uploads first. An existing schema without Flyway history needs a separate migration review.

Reserve a LAN address for the server. From SSH check who owns the web ports:

```bash
docker version
docker compose version
docker ps --format 'table {{.Names}}\t{{.Ports}}'
sudo ss -ltnp | grep -E ':(80|443|18080) '
sudo apt update
sudo apt install git openssl curl
```

Use current Docker Engine (28+ for loopback isolation) and the Compose plugin. If `docker compose` is missing, follow [Docker's Debian instructions](https://docs.docker.com/engine/install/debian/) for your existing installation. Docker access is root-equivalent. Keep the CasaOS dashboard and proxy admin UI LAN-only. If CasaOS owns port 80, change its dashboard port in CasaOS settings and verify access before assigning 80 to Nginx.

Push the deployment files to your Git remote first. Replace `YOUR_REPO_URL` below. Run all subsequent commands from this checkout as the same Docker-capable user.

```bash
git clone YOUR_REPO_URL ~/smp-portal
cd ~/smp-portal
./scripts/portal init
./scripts/portal config -q
./scripts/portal up -d --build --wait --wait-timeout 240
./scripts/portal ps
curl -sS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:18080/
```

Expect HTTP 200. The first build downloads Java, Maven dependencies and FFmpeg; Java and MariaDB run inside Docker. If 18080 is taken, set `PORTAL_PORT=18081` in `.env` before starting and change the upstream and checks accordingly.

`init` creates `secrets/` once (directory mode 700; individual files readable by container users). Save an encrypted copy off-server. MariaDB reads these passwords on **first initialization**. Regenerating files will not reset database accounts. The project name `smp-portal` keeps named volumes stable across updates. Check `docker info --format '{{.DockerRootDir}}'` for the storage location; it may be on the Debian system disk rather than your CasaOS data drive.

## 2. Connect your domain

Use a dedicated hostname, e.g. `portal.example.com`, at `/`. For public access, create an A record pointing to your public IPv4 address. Use dynamic DNS if it changes. Only add AAAA if IPv6 routing and firewall rules work. Forward TCP 80 and 443 on the router to **Nginx only**. Never forward 18080, 3306 or admin ports. If your ISP uses CGNAT, ordinary IPv4 forwarding won't work; use a VPN or private DNS with a DNS challenge for LAN-only access. Public visitors can register accounts; keep access private if that's unwanted.

Choose **one** path below. The proxy must terminate HTTPS and overwrite client-supplied forwarded headers. The app trusts them and sets secure session cookies; use HTTPS for login.

### A. Nginx installed directly on this Debian host

```bash
sudo cp deploy/nginx.conf /etc/nginx/sites-available/smp-portal
sudoedit /etc/nginx/sites-available/smp-portal
# Replace portal.example.com with your hostname.
sudo ln -s /etc/nginx/sites-available/smp-portal /etc/nginx/sites-enabled/smp-portal
sudo nginx -t && sudo systemctl reload nginx
sudo apt install certbot python3-certbot-nginx
sudo certbot --nginx --redirect -d portal.example.com
sudo certbot renew --dry-run
```

Use your real hostname in the Certbot command. If Nginx already manages a certificate for this host, merge the supplied location and upload limit into its HTTPS server instead of creating a duplicate server.

### B. Nginx Proxy Manager in Docker on the same server

Inside a proxy container, `127.0.0.1` points to the proxy itself. Connect only the proxy and portal app to a dedicated network:

```bash
docker network create smp-portal-proxy
docker network connect smp-portal-proxy YOUR_PROXY_CONTAINER
touch .portal-proxy
./scripts/portal up -d --wait
```

Replace `YOUR_PROXY_CONTAINER` with its name from `docker ps`. A proxy recreation loses a manual connection. Persist it in the proxy's Compose configuration by declaring `smp-portal-proxy: {external: true}` under top-level `networks` and adding `smp-portal-proxy` alongside its existing service networks, or reconnect after CasaOS updates.

In **Hosts → Proxy Hosts → Add Proxy Host**, enter your domain, scheme `http`, forward hostname `smp-portal-web`, port `8080`. Leave caching off. Under **SSL**, request a Let's Encrypt certificate and enable Force SSL. Under **Advanced** add:

```nginx
client_max_body_size 52m;
proxy_read_timeout 120s;
```

Check the generated proxy location passes the original Host and `X-Forwarded-Proto`, overwrites `X-Forwarded-For` with `$remote_addr` and clears `Forwarded`, `X-Forwarded-Host`, `X-Forwarded-Port` and `X-Forwarded-Prefix` from clients. If your version passes these through, use a custom location with the header directives from `deploy/nginx.conf` before public exposure. Server-level `proxy_set_header` directives may be overridden by the location. For plain containerized Nginx use the same network and change the sample upstream to `http://smp-portal-web:8080`.

### Verify and grant admin

From outside your Wi-Fi check HTTP redirects to HTTPS, then open the HTTPS site, register, log in and test a draft with media. If only home Wi-Fi fails, configure local DNS to point the hostname to Nginx's LAN address.

```bash
curl -I http://portal.example.com/
curl -i -sS https://portal.example.com/ -o /dev/null -w '%{http_code}\n'
./scripts/portal admin --list
./scripts/portal admin 42
```

Replace `42` with your verified player ID. Check the displayed name before typing `ADMIN`, then sign out and back in.

## 3. Find problems

```bash
cd ~/smp-portal
./scripts/portal ps -a
./scripts/portal logs --since 30m --tail 150 app mariadb
./scripts/portal logs -f --tail 50 app       # Ctrl+C leaves the app running
./scripts/portal exec app ls -lh /app/logs/archive
./scripts/portal exec app grep -F 'REQUEST_ID' /app/logs/app.log
docker stats --no-stream
df -h
docker system df
```

Copy `X-Request-ID` from the failed request's response headers in browser developer tools. Search for it in place of `REQUEST_ID`. The app retains compressed daily/20 MB archives for up to 30 days with a 500 MB cap. Docker additionally rotates console logs. Redact personal data, cookies and tokens before sharing logs.

| Symptom | First checks |
|---|---|
| 502 or timeout | Repeat the loopback curl from step 1. If it works, check Nginx upstream and network membership. On Debian use `sudo tail -n 80 /var/log/nginx/error.log`; for Proxy Manager use `docker logs --tail 80 YOUR_PROXY_CONTAINER`. Reload the proxy if it cached an old container IP. |
| Login loop or 403 | Check HTTPS, Host, forwarded scheme and secure cookies. Clear site cookies and reload the form after restarts. |
| 413 | Check the active Nginx site limit. Spring allows 50 MB per file and 52 MB total. |
| Access denied at startup | Verify original secret files, directory permissions and volume identity. Don't delete the database to reset passwords. |
| Flyway error | Read the first failed migration in app logs and inspect history below. Preserve a backup before repairs. Don't edit applied migrations or bypass validation. |
| Unhealthy / restarted | Health probes render `/` including a DB query. Check both logs, free disk and `docker inspect -f '{{.State.OOMKilled}}' "$(./scripts/portal ps -aq app)"`. Docker restarts exited processes; an unhealthy status alone doesn't restart one. After fixing the cause use `./scripts/portal restart app`. |

### Inspect database rows over SSH

Run `./scripts/portal db`. This shell has write privileges; use a read-only transaction for inspection. No database port or web admin tool is required.

```sql
START TRANSACTION READ ONLY;
SHOW TABLES;
DESCRIBE user;
SELECT user_id, display_name, status FROM user ORDER BY user_id DESC LIMIT 20;
SELECT table_name, action_type, record_id, changed_by FROM audit_log LIMIT 20;
SELECT installed_rank, version, description, success
FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 15;
ROLLBACK;
exit
```

## 4. Back up and update

```bash
git rev-parse HEAD
./scripts/portal backup
./scripts/portal ps
```

Record the commit with the backup. The script stops the web app while dumping MariaDB and copying uploads, then starts it again, including on normal error exits. Schedule downtime according to upload size. Sessions are lost. A `.partial` directory means the backup didn't finish. Check `ps` after interruptions. Keep encrypted copies of completed `backups/<UTC timestamp>/`, `secrets/`, `.env` and proxy settings off the server. Backups contain private data and aren't automatically pruned. Check disk space regularly, verify restores and remove old copies only after confirming another usable copy exists.

For nightly backups, `crontab -e` as the deployment user, adjusting the path and checking the log for failures:

```cron
15 3 * * * cd /home/YOUR_USER/smp-portal && ./scripts/portal backup >> "$HOME/portal-backup.log" 2>&1
```

Avoid overlapping updates with backups. After a successful backup, update with:

```bash
git pull --ff-only
./scripts/portal config -q
./scripts/portal build --pull app
./scripts/portal up -d --wait --wait-timeout 240
./scripts/portal logs --tail 60 app
```

Recheck HTTPS, login and an existing upload. Flyway applies schema changes on startup. For MariaDB patch updates review release notes, back up, then `./scripts/portal pull mariadb` before `up`. Avoid unattended database upgrades. To temporarily shut down use `./scripts/portal stop`; resume with `./scripts/portal up -d --wait`. **Never use `down -v` or prune volumes on this server**: the database, uploads and file logs live in Docker volumes.

### Restore drill or recovery

Use a **separate clean Docker host** with no `smp-portal` volumes. Importing the dump can replace existing tables. Keep public traffic off until verified. Check out the recorded commit, restore `secrets/` with its original permissions or run `init` once for a new database, and copy the backup directory. In Bash:

```bash
set -eo pipefail
b=backups/20261230T235803Z  # replace with your completed backup
gzip -t "$b/db.sql.gz"
test -d "$b/uploads"
./scripts/portal build app
./scripts/portal up -d --wait mariadb
gzip -dc "$b/db.sql.gz" | ./scripts/portal exec -T mariadb sh -ec '
  export MYSQL_PWD="$(cat "$MARIADB_ROOT_PASSWORD_FILE")"
  exec mariadb -uroot smpdb'
tar -C "$b/uploads" -cf - . | ./scripts/portal run --rm -T --no-deps \
  --entrypoint tar app -C /app/uploads -xf - --no-same-owner --no-same-permissions
./scripts/portal up -d --wait --wait-timeout 240
```

Check user rows, migration history, homepage and media before switching the proxy. For a failed release with schema changes, restore the matching backup and code together. A Git rollback alone cannot undo migrations.
