# No Go Outside · First working text-post release

The first usable path is registration → sign in → New post → Save draft → My drafts → edit → Publish → public feed. A draft is private. A published story is public even to people without accounts. Save explicitly before closing a tab. The first save locks the type. Publishing includes the edits currently in the form.

## Before running against any existing database

**Use an empty, separate MariaDB database for this version.** This is a clean-install implementation, not an in-place upgrade. V1 already had local changes and required two more fixes to run on MariaDB. An existing Flyway history can have a different checksum. The corrected V2 now runs and assumes an empty set of seed identities; it is not safe to replay against populated tables. Post procedure signatures have also changed. Back up data and inspect schema, seed rows and `flyway_schema_history` before planning a forward migration. Do not delete a volume, bypass validation, baseline or repair checksums to force a match.

## Reproduce the verification

From the repository root, as a regular Linux user with Java 21, Maven, Bash, Python 3, and the MariaDB server/client utilities installed:

```sh
./scripts/test-portal.sh
```

The script compiles a fresh source snapshot to avoid stale IDE-generated classes and uses a new temporary database on a loopback port and does not need the normal application credentials. Reports remain in `target/surefire-reports`. First run requires Maven dependency access. Do not run Maven clean while the script is running. A plain `mvn test` expects the dedicated test port and password supplied by this script.

For interactive development, provide `DB_URL` (a JDBC URL for a **new empty schema**), `DB_USERNAME` and `DB_PASSWORD` via your local environment. Use an account scoped to that schema with migration and routine privileges. Do not commit credentials. Start with `mvn spring-boot:run -Dspring-boot.run.arguments=--server.address=127.0.0.1` and open http://127.0.0.1:8080/. Use `SPRING_PROFILES_ACTIVE=dev` only for local troubleshooting. If Maven is reusing an old build, remove stale generated resources with a clean build first, with no running test instance.

## Troubleshooting and limitations

- Match the response's `X-Request-ID` or error page reference to `logs/app.log` (or `$LOG_PATH/app.log`). Treat logs as private. A redirect starts a separate request.
- Text only: History, Discussion, Lore, Guide. Discussion is a text category, not a comment system. No automatic saving, attachments, post-publication edits, deletion, voting, DMs or moderation UI in this flow. Permissions are loaded at sign-in.
- Do not enable `legacy` in a working deployment. It retains unfinished controllers for future porting, not a functioning compatibility mode. Old procedures outside this slice can still refer to obsolete columns. The older project overview and mockups describe more than is implemented.
- All 12 tests passed with Java 21 against both local MariaDB 13.1.2 and an isolated instance of the project’s Docker image (11.4.12). A separate HTTP smoke test against 13.1.2 verified registration, login, private draft creation, saving, logout, an app restart, a new login, resuming, publishing and public retrieval. The existing Docker database and volume were not started or modified. Flyway warns that 13.1.2 is newer than its verified range. Docker production secrets, health checks, backups and deployment have not been validated.
- Next: owner-protected screenshot attachments on saved drafts, then build details. Keep messaging out of the release scope.

## Change inventory

Paths are relative to the repository; Java prefix `…/` means `src/main/java/com/jayrodharv/ngosmpwebappspringboot/`. The working tree started with edited application properties and V1 plus a deleted file procedure. Their status is explicitly accounted for below. This document is the new implementation record.

| File | Change |
|---|---|
| `rc/main/java/com/jayrodharv/ngosmpwebappspringboot/config/MvcConfig.java` | Keep the old static upload mapping out of the default application. |
| `scripts/test-portal.sh` | Create a temporary local MariaDB instance, stop with diagnostics on readiness failure, run the Maven suite, then stop that instance and remove its temporary data. Cache Maven dependencies under target/portal-maven. |
| `…/config/SecurityConfig.java` | Public numeric post detail GETs; authenticated editors and drafts. Separate browser login redirects from API 401/403 errors. Removed the fixed-key remember-me configuration and public upload exception. CSRF remains enabled. |
| `…/controller/AuthController.java` | Validate registration input and bcrypt byte limit, preserve email/name on failure, translate known duplicates and log the new numeric ID. No raw exception text or passwords returned. |
| `…/controller/BuildController.java` | Gate behind legacy profile; let unexpected create/update/upload exceptions reach shared handling. |
| `…/controller/GenericErrorController.java` | Use safe shared error rendering for servlet errors instead of the container message. |
| `…/controller/HomeController.java` | Load the published journal, with page numbers starting at one. |
| `…/controller/ImageRestController.java` | Gate the old upload endpoint behind the legacy profile. |
| `…/controller/PostController.java` | Create, resume, save, validate and publish; redisplay invalid input and preserve rejected stale edits on a 409 page. |
| `…/controller/RoleController.java` | Gate unfinished role pages behind the legacy profile. |
| `…/controller/TagRestController.java` | Gate unfinished tag creation; the current TagService is an interface without a bean. |
| `…/controller/UserController.java` | Gate unfinished account-management pages, not login or registration. |
| `…/controller/VoteController.java` | Gate legacy vote pages; propagate unexpected vote failures rather than flashing raw messages. |
| `…/dao/PostDAO.java` | Bind parameters to the four post procedures; share one typed row mapping. |
| `…/dao/UserDAO.java` | Match the four registration, authentication, permission and role procedure names and handle numeric generated IDs. |
| `…/database/DatabaseExceptionTranslator.java` | Map only recognized registration conflicts. Propagate unrecognized database failures. |
| `…/dto/post/PostForm.java` | Normalize missing text to empty strings for drafts and cap title/body at 255/50,000 characters. |
| `…/dto/post/PostView.java` | Immutable read model for listings, detail and editing. |
| `…/exception/GlobalExceptionHandler.java` | Map validation, permission, unavailable DB and framework errors to HTTP status codes. Return safe HTML or API problem details; log server errors with the exception and correlate by request ID. No Referer redirects. |
| `…/logging/AppLogger.java` | Use numeric user IDs rather than email addresses in legacy activity logs. |
| `…/logging/RequestIdFilter.java` | Generate a UUID per request and expose it in X-Request-ID, the servlet request and scoped logging context. |
| `…/service/AuthorizationService.java` | Remove routine permission success chatter; warn on denied checks using numeric IDs. |
| `…/service/FileStorageService.java` | Preserve original I/O exceptions for diagnosis. This does not enable uploads. |
| `…/service/PostService.java` | Enforce permissions, owner-only draft lookup, allowed text types, nonblank publication, pagination, transactions and lifecycle logs. |
| `…/service/UserService.java` | Make registration transactional; reject non-active accounts without including email in errors. |
| `src/main/resources/application-dev.properties` | Retain local JDBC, Flyway and application DEBUG settings and disable template caching only in dev. |
| `src/main/resources/application.properties` | Use one recursive migration location; move detailed development logging and template cache preference into dev. Silence duplicate-value driver warnings that can contain email addresses. |
| `src/main/resources/db/migration/V1__initial_schema.sql` | Preserved local changes. Index only the first 191 characters of the custom text value, not all 1024. Restrict key updates on both post-reference FKs so the self-reference CHECK works; delete cascades remain. |
| `src/main/resources/db/migration/V2__seed_reference_data.sql` | Use the selected database instead of USE smpdb. Seed system config, align tag permission names, and supply slugs, authors and system flags for built-in types. |
| `src/main/resources/db/migration/V2_seed_reference_data.sql` | Renamed to the double-underscore Flyway filename below; not a second seed script. |
| `src/main/resources/db/migration/V3__post_drafts.sql` | Allow duplicate titles while retaining unique slugs. Add optimistic revisions and listing indexes. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_file_create.sql` | Already deleted in the working tree before this work. Not restored or otherwise changed. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_post_create.sql` | Create a private draft from a seeded system type and the signed-in author. Assign a UUID slug, return the generated ID. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_post_get.sql` | Select a published post or one owner's draft with author, dates, type and revision. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_post_list.sql` | Fetch paged summaries with 280-character excerpts. Pinned first, then newest, with an ID tie-breaker. Separate owner drafts from published results. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_post_update.sql` | One atomic conditional save/publish matching owner, draft state and revision. Record publication time and return affected count. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_user_login.sql` | Exclude system identities from interactive login. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_user_permission_list.sql` | Direct grants and denials take precedence over inherited permissions at login. |
| `src/main/resources/db/migration/repeatable/procedures/R__sp_user_register.sql` | Let Spring own the transaction. Look up the USER role and configured system account instead of assuming numeric IDs, and fail if defaults are missing. |
| `src/main/resources/logback-spring.xml` | Console plus one rolling file for all profiles. Include request IDs. Rotate daily or at 20 MB, retain up to 30 days and 500 MB. |
| `src/main/resources/static/css/main.css` | Add journal typography, single-column layout, navigation colors, article spacing, and wrapping for long text. |
| `src/main/resources/templates/auth/login.html` | Use shared errors and automatic CSRF rendering, show logout feedback, remove the remember-me checkbox. |
| `src/main/resources/templates/auth/register.html` | Retain non-secret fields, align input limits and rely on shared errors and automatic CSRF. |
| `src/main/resources/templates/error/generic.html` | Show HTTP status and reference ID, not internal failure text. |
| `src/main/resources/templates/fragments/footer.html` | Use No Go Outside branding. |
| `src/main/resources/templates/fragments/navbar.html` | Expose feed, registration/sign-in, permission-aware draft/new-post actions and POST sign-out; hide unfinished links. |
| `src/main/resources/templates/home.html` | Shared feed/draft list with empty states, excerpts, author or saved time and previous/next links. |
| `src/main/resources/templates/layouts/main.html` | Use No Go Outside in the layout title. |
| `src/main/resources/templates/post/detail.html` | New published article page with escaped text, line breaks, author and publication timestamp. |
| `src/main/resources/templates/post/form.html` | New draft composer with type fixed after first save, field errors, explicit save/publish controls and stale-edit recovery. |
| `src/test/java/com/jayrodharv/ngosmpwebappspringboot/NgosmpwebappspringbootApplicationTests.java` | Run the existing context smoke test with isolated test datasource settings. |
| `src/test/java/com/jayrodharv/ngosmpwebappspringboot/PortalTest.java` | Shared Spring test configuration pins both Flyway and JDBC to loopback ngo_test with test-only credentials. |
| `src/test/java/com/jayrodharv/ngosmpwebappspringboot/PortalTests.java` | Exercise real authentication, logout confirmation and session invalidation, access checks, CSRF, validation, error rendering, stale writes, pagination, draft privacy, HTML escaping and publication against MariaDB. |