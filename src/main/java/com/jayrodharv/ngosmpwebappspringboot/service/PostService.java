package com.jayrodharv.ngosmpwebappspringboot.service;

import java.util.List;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dao.PostDAO;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollDraft;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollEditor;
import com.jayrodharv.ngosmpwebappspringboot.pagination.PageRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

@Service
@Validated
@RequiredArgsConstructor
@Slf4j
public class PostService {
    public static final List<String> TYPES = List.of("build", "history", "discussion", "lore", "guide", "vote", "news", "announcement");

    public List<String> writableTypes(CustomUserDetails user) {
        return TYPES.stream().filter(type -> switch (type) {
            case "vote" -> user.hasPermission(Permission.VOTE_CREATE) && user.hasPermission(Permission.VOTE_EDIT_OWN)
                    && user.hasPermission(Permission.VOTE_VIEW);
            case "news" -> user.hasPermission(Permission.POST_PUBLISH_NEWS);
            case "announcement" -> user.hasPermission(Permission.POST_PUBLISH_ANNOUNCEMENT);
            case "build" -> user.hasPermission(Permission.BUILD_CREATE) && user.hasPermission(Permission.BUILD_EDIT_OWN);
            default -> true;
        }).toList();
    }

    private final PollEditor polls;
    private final PostDAO posts;
    private final AuthorizationService auth;
    private final ApplicationEventPublisher events;

    public record Published(long id) {}

    public record Page(List<PostView> items, int number, boolean hasNext) {}

    public List<PostDAO.Label> popular() {
        return posts.popular();
    }

    public Page feed(int page, String type, String search, String sort) {
        if (search.length() > 120 || type.length() > 50 || sort.length() > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return page(null, page, type, search, sort);
    }

    public Page drafts(CustomUserDetails user, int page) {
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        return page(user.getUserId(), page, "", "", "newest");
    }

    private Page page(Integer owner, int number, String type, String search, String sort) {
        int size = PageRequest.DEFAULT_SIZE;
        int current = Math.max(1, number);
        List<PostView> rows = posts.list(owner, size + 1, (long) (current - 1) * size, type, search, sort);
        return new Page(rows.stream().limit(size).toList(), current, rows.size() > size);
    }

    public PostView published(long id) {
        return find(id, null);
    }

    public boolean canUpdate(CustomUserDetails user, PostView post) {
        if (user == null || post.ownerId() != user.getUserId() || !user.hasPermission(Permission.POST_EDIT_OWN)) {
            return false;
        }
        return switch (post.type()) {
            case "vote" -> false; // Never change a question after publication.
            case "build" -> user.hasPermission(Permission.BUILD_EDIT_OWN);
            case "news" -> user.hasPermission(Permission.POST_PUBLISH_NEWS);
            case "announcement" -> user.hasPermission(Permission.POST_PUBLISH_ANNOUNCEMENT);
            default -> TYPES.contains(post.type());
        };
    }

    public boolean canRemove(CustomUserDetails user, PostView post) {
        if (user != null && post.type().equals("vote")) {
            return user.hasPermission(Permission.POST_DELETE_ALL) || user.hasPermission(Permission.VOTE_DELETE_ALL)
                    || (post.ownerId() == user.getUserId() && user.hasPermission(Permission.POST_DELETE_OWN)
                        && user.hasPermission(Permission.VOTE_DELETE_OWN));
        }
        return user != null && (user.hasPermission(Permission.POST_DELETE_ALL)
                || (post.ownerId() == user.getUserId() && user.hasPermission(Permission.POST_DELETE_OWN)));
    }

    public PostView editablePublished(CustomUserDetails user, long id) {
        PostView post = published(id);
        if (!canUpdate(user, post)) throw new AccessDeniedException("Cannot edit this post");
        return post;
    }

    @Transactional
    public boolean updatePublished(CustomUserDetails user, long id, long revision, @Valid PostForm form) {
        PostView post = editablePublished(user, id);
        if (form.title().isBlank() || form.body().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (revision < 0 || !posts.updatePublished(user.getUserId(), id, revision, form)) return false;
        posts.writeDetails(id, user.getUserId(), post.type(), form);
        log.info("Published post edited postId={} userId={}", id, user.getUserId());
        return true;
    }

    @Transactional
    public void remove(CustomUserDetails user, long id, long revision, boolean draft) {
        if (draft) {
            PostView owned = find(id, user.getUserId());
            if (owned.type().equals("vote")) auth.requirePermission(user, Permission.VOTE_DELETE_OWN);
            auth.requirePermission(user, Permission.POST_DELETE_OWN);
        } else if (!canRemove(user, published(id))) {
            throw new AccessDeniedException("Cannot remove this post");
        }
        if (revision < 0 || !posts.archive(user.getUserId(), id, revision, draft)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        posts.recordRemoval(user.getUserId(), id, draft);
        log.info("Post archived postId={} userId={} draft={}", id, user.getUserId(), draft);
    }

    public PostView draft(CustomUserDetails user, long id) {
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        PostView post = find(id, user.getUserId());
        requireSupported(post.type());
        if (post.type().equals("vote")) {
            auth.requirePermission(user, Permission.VOTE_VIEW);
            auth.requirePermission(user, Permission.VOTE_EDIT_OWN);
        }
        if (post.type().equals("build")) auth.requirePermission(user, Permission.BUILD_EDIT_OWN);
        return post;
    }

    private PostView find(long id, Integer owner) {
        if (id < 1 || id > 0xffff_ffffL) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return posts.find(id, owner).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void requireSupported(String type) {
        if (!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @Transactional
    public long create(CustomUserDetails user, String type, @Valid PostForm form) {
        auth.requirePermission(user, Permission.POST_CREATE);
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        if (!writableTypes(user).contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        long id = posts.create(user.getUserId(), type, form);
        if (type.equals("vote")) polls.create(id);
        posts.writeDetails(id, user.getUserId(), type, form);
        log.info("Draft created postId={} userId={} type={}", id, user.getUserId(), type);
        return id;
    }

    @Transactional
    public boolean save(CustomUserDetails user, long id, long revision, @Valid PostForm form, boolean publish, PollDraft poll) {
        PostView draft = draft(user, id);
        if (publish) {
            auth.requirePermission(user, Permission.POST_CREATE);
            switch (draft.type()) {
                case "vote" -> auth.requirePermission(user, Permission.VOTE_CREATE);
                case "news" -> auth.requirePermission(user, Permission.POST_PUBLISH_NEWS);
                case "announcement" -> auth.requirePermission(user, Permission.POST_PUBLISH_ANNOUNCEMENT);
                case "build" -> auth.requirePermission(user, Permission.BUILD_CREATE);
            }
            if (form.title().isBlank() || form.body().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }
        if (revision < 0) return false;
        boolean vote = draft.type().equals("vote");
        if (vote && !polls.save(id, user.getUserId(), revision, poll, publish)) return false;
        if (!posts.save(user.getUserId(), id, revision, form, publish)) {
            if (vote) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return false;
        }
        posts.writeDetails(id, user.getUserId(), draft.type(), form);
        if (publish) events.publishEvent(new Published(id));
        log.info("Post {} postId={} userId={}", publish ? "published" : "saved", id, user.getUserId());
        return true;
    }
}
