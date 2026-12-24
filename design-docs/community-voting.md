# Community votes

Voting is a post type. Open **Votes → Create vote** or select **Vote** in the post wizard. The title is the question; the description supplies context. Drafts are private to their creator. The vote directory at `/votes` separates Active, Pending, Concluded and My drafts. Public votes also appear in the feed, on player profiles and in the `vote` feed filter, with the usual post comments and moderation controls.

## Creating a ballot

1. Enter a question and description. Next creates a private draft.
2. Add 2–20 distinct choices, with optional descriptions. Use a selection limit of one for radio buttons or a larger limit for checkboxes. Set either, both or neither of the opening and closing times. The browser displays local time, with UTC stored in MariaDB. Without a start, the vote opens at publication. Without an end, it stays open until closed.
3. Upload images and videos as usual. The image picker lets you assign one or more uploaded images to each option. Unassigned media appears in the post gallery. Uncheck to detach an image from a choice; remove the upload from the queue to remove it from the post too. Media uploads persist immediately; save the draft to persist option assignments.
4. Publishing locks the question, options and media. This prevents changing what existing ballots mean. Start a different post if the choices themselves need to change.

## Voting and results

Signed-in players with `VOTE_VIEW` and `VOTE_CAST` may cast, replace or withdraw a ballot while voting is active. Voters see results after voting. Everyone can see results after closing. Each percentage is the number selecting the option divided by the number of distinct voters. With multiple selections the percentages can total more than 100%. The UI never lists individual voters. This is not anonymous voting: `user_vote` stores account IDs for ballot enforcement.

The owner with `VOTE_EDIT_OWN`, or staff with `VOTE_EDIT_ALL`, can close an active vote early. On a concluded vote, **Restart vote** requires confirmation. This permanently clears just that vote’s ballots, advances its round and opens it immediately with no end time. The post, images, options and comments remain. Closing and restarting are recorded in the staff activity log. Old ballot forms cannot submit into a new round.

## Implementation

- Flyway V8 adds `vote.round_number` and grants vote creation, own editing and own deletion to USER and MODERATOR. Existing per-player overrides still take priority. Creation also requires standard post creation and editing permissions. Removal uses normal post moderation, with `VOTE_DELETE_OWN` for owners and `VOTE_DELETE_ALL` for delegated vote moderation.
- `PollDraft` and `PollEditor` validate options, times and image ownership within the versioned post save. `PollService` reads and locks ballots. `PollController` handles the directory and CSRF-protected POST actions under `/votes/{id}`. `PostController` renders votes in the normal wizard and post detail pages.
- The actual schema uses `vote_option_file`, and `user_vote` links to a vote through `vote_option`, not through a separate vote ID. The existing MariaDB triggers maintain counts. The old legacy controller and draft SQL routines are not used by this flow.
- Run `./scripts/test-portal.sh` for isolated MariaDB regression tests. The live Docker database is not used by this script.
