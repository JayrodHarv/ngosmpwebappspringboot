# SMP Portal on Debian / CasaOS

Use SSH and Docker Compose for this stack. CasaOS can keep managing your other apps. Avoid importing a second copy in CasaOS: this deployment builds from source, merges Compose files and mounts local secrets. **Use `./scripts/portal` for production**. Plain `docker compose up` loads development settings and exposes the database.

**Using a NAS or external disk?** Read [Storage and configuration](#5-storage-and-configuration) before the first `up`. For an existing install follow the migration steps there before changing storage.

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
# Optional: configure storage now (section 5).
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

### Server Timeline

`/timeline` shows published world posts and their associated posts. Flyway V12 imports 20 historical worlds and 22 play periods as system-owned records. It leaves existing posts unassigned. Imported posts use the first recorded start date as their feed date and do not send Discord notifications. Dates marked “Est.” are estimates; an open end is shown as a dashed marker.

ADMIN receives `WORLD_MANAGE`. Grant this permission only to trusted curators: combined with normal post permissions it allows creating worlds and editing **all published worlds**, including imported ones. Drafts remain private. Use **Server Timeline → Create world**, add one or more play periods, then optionally upload a landscape image in the Media step. The first unblocked image is the banner. Use the star in Manage media to change it.

Players can choose a world and an optional **Event date and time (UTC)** in **Post Details** or when editing a post. Published votes have a separate **Edit event time** control that keeps the ballot locked. Event time takes precedence over Date Built and publication time. Dated posts without a world appear under **Other events**. A world's event adds a marker alongside its play periods. Archiving a world hides its associations without removing the linked posts.

World colors and community tags share 294 swatches, separated by at least 0.05 in OKLab. In **Post Details**, choose a world color or type a new tag name and press Enter to pick a color. Click a new tag to change its color before saving. A saved tag keeps its color wherever it appears. Drafts reserve colors too. Archiving a world frees its swatch; removing the last active use of a tag frees that tag’s swatch. If the palette is full, reuse an existing tag or release an unused color.

V13 upgrades existing event dates to midnight UTC. Under **Admin dashboard → Tags**, admins and moderators can search published community tags and edit their names, descriptions and colors. Changes apply to all linked posts and drafts. Draft-only tags stay private. Access requires `ADMIN_DASHBOARD` and `TAG_EDIT_ALL`.

### Optional Discord notifications

Create a webhook in the destination Discord channel under **Edit Channel → Integrations → Webhooks**.
Set `DISCORD_WEBHOOK_URL` to the copied webhook URL and `PORTAL_PUBLIC_URL` to the public HTTPS
address (for example `https://portal.example.org`) in the production `.env`. Keep the webhook
secret: restrict `.env` permissions and avoid sharing expanded Compose configuration.
Run `./scripts/portal up -d --build --wait` to apply changes.

Each newly published post sends its link and a Discord preview after the database commit.
The card shows the title, author, a short excerpt, post type, publication time and the cover image
or first available unblocked image. Video-only posts use a text card. Discord must be able to fetch
the portal's public images over HTTPS. Drafts and edits stay silent. Discord keeps its own copy
of the preview, so later changes or removal on the portal do not update the sent message.
Delivery is best effort; failures appear in the app logs and are not retried. Clear
`DISCORD_WEBHOOK_URL` to disable notifications.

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

### DBeaver from a LAN computer

After deploying this version with `./scripts/portal up -d --build --wait`, run on Debian:

```bash
./scripts/portal reader
cat secrets/db_reader_password.txt
./scripts/portal port mariadb 3306
```

Expect `127.0.0.1:13306`. Use Docker Engine 28+ and keep 13306 off the router and out of Nginx. If occupied, set `PORTAL_DB_PORT=13307` in `.env`, rerun `up -d --wait` and use that port below. Changing the mapping recreates the DB container; schedule a brief interruption.

1. In DBeaver select **New connection → MariaDB**. On **Main** enter host `127.0.0.1`, port `13306`, database `smpdb`, user `portal_reader` and the password above.
2. Enable **SSH tunnel** under SSH/network settings. Enter the Debian server's **LAN IP**, SSH port (usually `22`), Linux username and SSH key. Verify the host key. The SSH account needs local TCP forwarding to `127.0.0.1:13306`.
3. Test the tunnel, then **Test Connection**. Expand `smpdb → Tables`, right-click a table and select **View Data**. Try `post`, `file`, `audit_log` or `flyway_schema_history`.

The reader can inspect **all** tables including private data and password hashes. Keep credentials private. Use `./scripts/portal db` for intentional writes. To rotate, move `secrets/db_reader_password.txt` aside, rerun `reader`, then update DBeaver. Recreate this account after restoring to a new database server.

### Manage uploaded media

Sign in as a full ADMIN and open **Administration → Manage uploads** (`/admin/uploads`). Search by generated name, file ID or hash. Review previews, download originals and check the first uploader, post IDs and portrait count. This includes private drafts and detached database records. Files without a database record won't appear.

**Block everywhere** disables normal media access for that file across posts, votes and portraits. Identical uploads share a file. Use **Blocked only → Restore** to reverse the action. Actions appear in `audit_log`. Blocking preserves the bytes and references; it doesn't reclaim space or recall downloaded copies. Avoid deleting files directly from the volume. Check size with `./scripts/portal exec app du -sh /app/uploads`.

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

### Automatic online database backups

On Debian with systemd, run once from the permanent checkout as your non-root deployment user with Docker access and sudo. This runs an initial backup and installs a persistent timer that catches up after downtime. If you installed the previous nightly cron job, remove it or move it to a different time.

```bash
./scripts/portal enable-backups
systemctl list-timers portal-backup.timer
sudo journalctl -u portal-backup.service -n 30
./scripts/portal storage  # see Backups; default directory shown below
ls -lh backups/database/  # substitute the configured backup path if different
```

Defaults: **03:15 server time**, latest **14 successful dumps**, retry failures after 10 minutes. Each run takes a transactional snapshot with routines, triggers and events, checks gzip integrity and then prunes old database dumps. Keep migrations outside the backup window. `./scripts/portal backup-db` runs the same task manually with the default retention. Scheduled and manual backups share a lock.

- Change schedule: `sudo systemctl edit portal-backup.timer`. Under `[Timer]` add a blank `OnCalendar=` line followed by e.g. `OnCalendar=*-*-* 02:00:00`. Run `sudo systemctl restart portal-backup.timer`.
- Change retention: `sudo systemctl edit portal-backup.service`, under `[Service]` add `Environment=PORTAL_BACKUP_KEEP=30`. Use `PORTAL_BACKUP_KEEP=30 ./scripts/portal backup-db` for matching manual runs.
- Disable before retiring the stack: `sudo systemctl disable --now portal-backup.timer` and `sudo systemctl stop portal-backup.service`. Reinstall if moving the checkout.
- Copy dumps encrypted off-host. Test a restore on a clean server using the SQL import below with the chosen `.sql.gz` path. These dumps exclude uploads and database accounts. For complete recovery keep matching media backups too.

### Full backup with uploads

```bash
git rev-parse HEAD
./scripts/portal backup
./scripts/portal ps
```

Record the commit with the backup. The script stops the web app while dumping MariaDB and copying uploads, then starts it again, including on normal error exits. Schedule downtime according to upload size. Sessions are lost. A `.partial` directory means the backup didn't finish. Check `ps` after interruptions. Keep encrypted copies of completed `backups/<UTC timestamp>/`, `secrets/`, `.env` and proxy settings off the server. Backups contain private data and aren't automatically pruned. Check disk space regularly, verify restores and remove old copies only after confirming another usable copy exists.

Optional weekly full backup: `crontab -e` as the deployment user, adjusting the path and checking the log for failures:

```cron
15 5 * * 0 cd /home/YOUR_USER/smp-portal && ./scripts/portal backup >> "$HOME/portal-backup.log" 2>&1
```

Avoid overlapping updates with backups. After a successful backup, update with:

```bash
git pull --ff-only
./scripts/portal config -q
./scripts/portal build --pull app
./scripts/portal up -d --wait --wait-timeout 240
./scripts/portal logs --tail 60 app
```

Recheck HTTPS, login and an existing upload. Flyway applies schema changes on startup. For MariaDB patch updates review release notes, back up, then `./scripts/portal pull mariadb` before `up`. Avoid unattended database upgrades. To temporarily shut down use `./scripts/portal stop`; resume with `./scripts/portal up -d --wait`. **Never use `down -v` or prune volumes on this server**: the default database, uploads and file logs live in Docker volumes.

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

## 5. Storage and configuration

### Choose where data lives

For a **200 GB SSD + 4 TB NAS**, first check what Debian actually sees:

```bash
lsblk -f
findmnt -o TARGET,SOURCE,FSTYPE,OPTIONS
docker info --format '{{.DockerRootDir}}'
./scripts/portal storage
```

| Storage presented to Debian | Recommended placement |
|---|---|
| Network share (`nfs4`, `nfs` or `cifs`/SMB) | Keep live MariaDB on SSD. Put uploads and nightly SQL dumps on the NAS. Large media bytes live outside MariaDB. Prefer NFSv4 for Linux permissions. |
| Direct USB/SATA disk formatted ext4 or XFS | Both live MariaDB and uploads can use that disk. Keep an independent backup elsewhere. |
| NAS offering iSCSI | A dedicated single-host LUN formatted ext4/XFS can hold MariaDB. Ensure reliable writes, network and power, and reconnect the LUN before Docker starts. Never mount it read/write on two hosts. |

The wrapper rejects network filesystems for live MariaDB because database locking, durable writes and failure recovery depend on the filesystem. Don't format an existing NAS share or disk containing data. Docker images, build cache, logs and any unselected volumes remain on Docker's disk. Check `df -h` and `docker system df` periodically.

### Production settings reference

Paths below are relative to the checkout unless absolute. Files starting with `.portal-` and `.env` are local settings; save copies with your recovery notes.

| Setting | Default | How to change |
|---|---|---|
| `PORTAL_PORT` | `18080` on loopback | `.env`; update host Nginx upstream too |
| `PORTAL_DB_PORT` | `13306` on loopback | `.env`; update DBeaver tunnel destination |
| `.portal-proxy` | absent | Create empty file for external `smp-portal-proxy` network (section 2B) |
| `database` in `.portal-storage` | Docker `mariadb_data` | Absolute mount point; uses `smp-portal/database` below it |
| `uploads` in `.portal-storage` | Docker `post_uploads` | Absolute mount point; uses `smp-portal/uploads` below it |
| `backups` in `.portal-storage` | `./backups` | Absolute mount point; uses `smp-portal/backups` for both full backups and `database/*.sql.gz` |
| `PORTAL_BACKUP_KEEP` | `14` database dumps, range 1–9999 | Shell environment or systemd service override, **not** `.env`. Full backups have no automatic pruning. |
| Backup schedule | Disabled until `enable-backups`, then daily 03:15 local | systemd timer override, section 4 |
| Credentials | `secrets/db_{root,app,reader}_password.txt` | `init` for root/app and `reader` for DBeaver. Changing root/app files alone won't rotate accounts. |
| App memory / JVM | 768 MiB container limit, empty `JAVA_OPTS` | `app.mem_limit` and `app.environment.JAVA_OPTS` in `docker-compose.prod.yml` |
| Upload limits | 50 MB/file, 52 MB/request, 20 attachments/post | Spring multipart properties and Nginx `client_max_body_size`; `MediaService` also enforces file size and count |
| Logs | `app_logs` volume plus Docker local logs | `src/main/resources/logback-spring.xml` and `x-logging` in production Compose |
| Public hostname / TLS | Supplied by Nginx | Configure at the proxy (section 2); keep forwarded headers and secure cookies enabled |

Apply port/proxy changes with `./scripts/portal up -d --wait`. Rebuild with `--build` after changing packaged app resources or code. `restart` alone doesn't apply Compose changes.

### Mount the 4 TB storage

Use the exact **mount point** from `findmnt`, not a CasaOS display name or an arbitrary subfolder. If CasaOS already mounts it persistently, reuse that mount. Otherwise, for example, create `/mnt/portal-nas` and use **one** matching entry in `/etc/fstab`, replacing the example source:

```fstab
# NFSv4: install nfs-common; restrict this export to the Debian host.
192.168.1.50:/portal /mnt/portal-nas nfs4 rw,hard,_netdev,nofail 0 0
# OR existing direct ext4 disk: use its UUID from lsblk -f.
UUID=YOUR-UUID /mnt/portal-nas ext4 defaults,nofail 0 2
```

```bash
sudo mkdir -p /mnt/portal-nas
sudoedit /etc/fstab
sudo systemctl daemon-reload
sudo mount /mnt/portal-nas
findmnt --mountpoint /mnt/portal-nas
```

For SMB use a persistent Debian CIFS mount with a root-only credentials file, restricted NAS account and permissions for the app and backup writer. Verify create, rename, delete and backup restore before relying on it. Do not share private uploads via a public CasaOS folder or Nginx alias.

**Only after verifying the mount**, create dedicated directories. From the checkout, after `init`, use the image IDs below for ordinary rootful Docker. With user namespace remapping, use the mapped host IDs. For NFS root squashing or SMB, set equivalent permissions on the NAS itself.

```bash
./scripts/portal build app
./scripts/portal pull mariadb
docker run --rm --entrypoint id smp-portal-app:latest
docker run --rm --entrypoint id mariadb:11.4 mysql
id  # deployment user owns backups
```

Example for a writable local disk with app `101:101` and mysql `999:999`. Substitute the reported IDs. Use new empty directories only:

```bash
root=/mnt/portal-nas
if mountpoint -q "$root"; then
  sudo install -d -m 755 "$root/smp-portal"
  sudo install -d -m 700 -o 101 -g 101 "$root/smp-portal/uploads"
  sudo install -d -m 700 -o "$(id -u)" -g "$(id -g)" "$root/smp-portal/backups"
  # Only on ext4/XFS when moving live MariaDB:
  # sudo install -d -m 700 -o 999 -g 999 "$root/smp-portal/database"
fi
```

### Fresh installation

Create `.portal-storage` in the repository root. Use one unquoted `key=/mountpoint` per line, no spaces. Omit any line to keep its default. These paths are independent.

```ini
uploads=/mnt/portal-nas
backups=/mnt/portal-nas
# Uncomment only on an ext4/XFS mount with a prepared database directory:
#database=/mnt/portal-nas
```

```bash
./scripts/portal storage
./scripts/portal config -q
./scripts/portal up -d --wait
./scripts/portal exec app df -h /app/uploads
./scripts/portal exec mariadb df -h /var/lib/mysql
./scripts/portal backup-db
```

Verify a real upload and download. The wrapper checks configured mounts before startup and backups. Docker itself can restart containers without calling the wrapper. Keep the underlying SSD mount point **empty** when unmounted; Compose won't create missing bind directories. With `nofail`, Debian can boot without the disk. Test a reboot: if containers failed to start, restore the mount, verify `storage`, then run `up -d --wait`. Stop the stack before unmounting or disconnecting storage. Never remove `.portal-storage` as a workaround for an offline NAS.

### Migrate an existing installation

Changing a path doesn't copy data. An empty database directory starts a new database. Keep the old volumes intact and block writes at Nginx throughout the move.

1. Pause scheduled jobs (`sudo systemctl stop portal-backup.timer` if enabled, and check no backup is running). Prepare the mount and permissions above. Initially set **only** `backups=/mnt/portal-nas` in `.portal-storage` so the full backup doesn't fill your SSD. Older backups remain at their previous location.
2. Run `./scripts/portal storage` and `./scripts/portal backup`. Save the printed directory and verify it contains `uploads/` and a readable `db.sql.gz`. Make an independent copy. Run `./scripts/portal stop`.
3. Add the desired `uploads` and/or `database` lines. Check `./scripts/portal storage` and `./scripts/portal config`. Verify the new target directories are empty. In Bash, run **only the restore steps for data you're moving**:

```bash
set -eo pipefail
b=/mnt/portal-nas/smp-portal/backups/REPLACE_WITH_TIMESTAMP
gzip -t "$b/db.sql.gz"
test -d "$b/uploads"
./scripts/portal up -d --wait mariadb

# ONLY if switching the live database to a new empty directory:
# gzip -dc "$b/db.sql.gz" | ./scripts/portal exec -T mariadb sh -ec \
#   'export MYSQL_PWD="$(cat "$MARIADB_ROOT_PASSWORD_FILE")"; exec mariadb -uroot smpdb'
# ./scripts/portal reader  # if using DBeaver

# ONLY if switching uploads to a new empty directory:
tar -C "$b/uploads" -cf - . | ./scripts/portal run --rm -T --no-deps \
  --entrypoint tar app -C /app/uploads -xf - --no-same-owner --no-same-permissions
./scripts/portal up -d --wait
```

4. Check `df` in both containers as above, inspect user rows, test existing media and a new upload, then test `backup-db`. Restart the timer if previously enabled and reopen traffic. If verification fails **before accepting new writes**, stop the stack, restore the old storage settings and run `up -d --wait`. After new writes, reconcile the data first.

Backup copies on the same NAS protect against some operator errors, **not NAS failure**. Keep encrypted copies on another device. Full backups duplicate all uploads each time; allow room for the originals and copies.
