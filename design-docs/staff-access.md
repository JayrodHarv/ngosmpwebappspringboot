# Staff access

## First administrator (local Docker installation)

Register normally. Open **My profile** and note the numeric ID in `/players/ID`. In the repository root run `./scripts/make-admin.sh --list`, verify the player ID and display name, then run `./scripts/make-admin.sh ID` with that number. Confirm by typing `ADMIN`. Refresh the site and choose **Admin dashboard** or visit `/admin`. There is no default password, public bootstrap route, or automatic first-user promotion.

The script uses the existing `ngo-posts-mariadb-1` container. Set `NGO_DB_CONTAINER` only for another intended installation. It refuses inactive, locked and system accounts, checks the resulting membership and records new promotions under the system identity. Running it twice does not duplicate the grant. It does not clear individual denials.

## Managing access

- **Overview** shows aggregate counts, media size, recent published posts and, with `AUDIT_VIEW`, the last 20 staff changes. Draft bodies, passwords and private messages are not listed.
- **Players** searches display names. Select a player to inspect memberships, lock or unlock the account, and inspect or change individual permissions. Inherit removes the override. Grant allows the permission; Deny blocks it. ADMIN always has every permission. Stored overrides apply again if ADMIN is removed. Changes are checked on the next request. Locking signs the player out on their next request.
- **Roles** shows membership and permission counts. Create a named role, optionally set its color and description, then add permissions. Assign it on each player page. Memberships combine. Remove all assignments before deleting a role.
- **USER** is assigned during registration. **ADMIN** has all seeded permissions. **MODERATOR** can manage ordinary players and community roles, not staff or privileged grants. The three built-ins are protected. Staff cannot directly change their own account. Only admins can assign built-in roles. Give admin access only to trusted operators.
- A custom staff role needs `ADMIN_DASHBOARD` plus the relevant view and action permissions: `USER_LIST_VIEW`, `USER_LOCK`, `ROLE_VIEW`, `ROLE_CREATE`, `ROLE_EDIT`, `ROLE_DELETE`, `ROLE_ASSIGN`, `PERMISSION_VIEW`, `PERMISSION_ASSIGN`. Non-admin delegation is limited to USER permissions the actor holds. Roles shared with staff are protected from non-admin editing.

## Post moderation

Open a published post from the feed or the dashboard's latest posts. Choose **Edit post** below the byline. Authors use `POST_EDIT_OWN`. Admins and moderators have `POST_EDIT_ALL` and `BUILD_EDIT_ALL` to edit other players' published posts, builds and attached media. Saving preserves the author and records the editor. Drafts stay private.

News and announcements require the corresponding publishing permission. Worlds require `WORLD_MANAGE`. Editing another player's vote event time requires `POST_EDIT_ALL`, `VOTE_EDIT_ALL` and `VOTE_VIEW`. Published ballots stay locked.

`POST_DELETE_OWN` allows deleting your own posts and discarding your private drafts. Admins and moderators have `POST_DELETE_ALL` for removal of published posts. Edit and removal permissions can also be granted individually or through a role without dashboard access.

Removal changes the status to `ARCHIVED`. The post, comments and media links are no longer public; the data remains stored, and shared files still work on other posts. There is no restore button. Removal is recorded in Recent activity. Both updates and removal check the revision to protect newer changes.

## Implementation

Flyway V6 adds moderator defaults, dashboard and comment permissions. Existing `user_role`, `role_permission`, `user_permission`, `audit_log` and `sp_user_permission_list` provide storage and effective access. `AccessRefreshFilter` refreshes the authenticated principal. Admin reads live in `AdminQueries`, mutations in `AccessManagement`, routes in `AdminController`. Staff writes recheck authorization under a shared database lock and audit changes in the same transaction. Legacy controllers remain disabled.

Vote permissions and ballot management are described in [Community votes](community-voting.md). Existing public content stays public. News and announcement creation and publishing require their corresponding publishing permission; build drafts, media uploads and comments also have capability checks.

Run `./scripts/test-portal.sh` against the isolated test database for regression coverage.
