# Community UI and post media

This update supersedes the text-only limitations in `text-post-implementation.md`. The five distinct screens in `UI Mockups.drawio` guided the active application. The castle and mark are crops of the supplied design. The homepage shows recent posts rather than invented featured content. Voting, conversations, comments and moderation remain out of scope.

## Using it

- Home `/`, feed `/feed`, drafts `/posts/drafts`, create `/posts/new`. Use the avatar menu or the feed's Create Post button.
- Basic Info saves a private draft. Edit details, then add media. Save Draft or Publish Post saves your current text, build coordinates, date and tags. Media changes save independently and immediately. There is no background text autosave.
- On an existing published post, its author can choose Manage media. Click Done to reload the public gallery. The first item is the cover. Removing an item detaches it; it does not erase a potentially shared file from disk.
- Up to 20 attachments, each up to 50 MiB. JPEG, PNG, WebP, MP4, MOV and WebM. Media is not transcoded. Browser playback depends on the underlying codecs. Unsupported playback can still be downloaded.

## Implementation

- Replaced the active layout, navigation, alerts, footer, authentication, error, landing, post detail and wizard templates. Added feed, entry and media fragments, responsive CSS, local DM Sans and Lucide assets with licenses, `portal.js` and `media.js`. Pixel avatars are generated locally, not linked to Minecraft accounts.
- `HomeController`, `PostController`, `PostService`, `PostDAO`, `PostForm`, `PostView`, `sp_post_get` and `sp_post_list`: search, type filters, sorting, tag links, build metadata, ownership and batched cover loading. V4 seeds the Community label category. The login principal now includes display name; the UI does not use account emails for bylines.
- `media/`: attachment DTO, controller, service and ffprobe inspection. POST `/posts/{postId}/media` accepts one `file` per multipart request. POST `/posts/{postId}/media/{fileId}/{action}` supports `left`, `right`, `cover`, `remove`. Writes require ownership, edit permission and CSRF. Changes serialize against the parent post. GET `/media/{postId}/{fileId}` verifies the association and visibility, supports byte ranges and uses no-store. Security configuration and error advice handle these routes. The old public upload mapping remains disabled.
- Files are staged before inspection, named by content hash, and stored outside the static site. The service populates file, image/video and post_file rows. Duplicate data can be shared; names are generated to avoid exposing another uploader's filenames. Unreferenced blobs are retained; a future cleanup job must check all references. Back up the database and upload volume together.
- Both Dockerfiles add ffmpeg for ffprobe. Compose mounts `post_uploads` at `/app/uploads`. Rebuild the app when updating, keeping the same Compose project name. Never use `down -v` unless intentionally deleting local data. Native development requires ffprobe on PATH.

## Verification

`./scripts/test-portal.sh` checks MariaDB integration including build metadata, filters, draft media privacy, duplicate handling, partial reads, publishing and detachment. The test configuration uses separate upload storage. A separate Chromium check with an isolated MariaDB 11.4 instance exercised registration, login, composing a build, a WebP plus WebM upload, draft privacy, publication, playback, changing the cover, reordering, removing, reattaching, and desktop/mobile rendering. Test posts were not added to the running development database.
