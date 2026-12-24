# Post comments

Every published post, including a discussion, has one public thread. The feed links to `#comments`. Pages show 20 comments, newest first (`?commentPage=2#comments`). Replies include the current parent author and a short excerpt. Removing the parent leaves the replies intact, without a quote.

Signed-in active players can submit plain text (1–2,000 characters). All writes use CSRF-protected forms and derive identity from the session:

- `POST /posts/{post}/comments`: `body`, optional `parentId` on that post.
- `POST /posts/{post}/comments/{id}/edit`: `body`, optional return `page`, author only.
- `POST /posts/{post}/comments/{id}/delete`: optional return `page`, author only.

`CommentService` locks the published post during writes. It uses existing `message` and `post_comment` tables and filters on `COMMENT` for counts, quotes, lists and mutation targets. Direct messages are not enabled. The Flyway repeatable procedures `sp_post_get` and `sp_post_list` supply counts; no new tables are required. Logs include identifiers, not comment text.

Run `./scripts/test-portal.sh` to exercise this feature against isolated MariaDB. Tests include ownership, escaping, pagination, private-message isolation, and preserving replies after deletion.
