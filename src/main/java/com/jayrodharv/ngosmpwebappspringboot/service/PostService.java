package com.jayrodharv.ngosmpwebappspringboot.service;

import java.util.List;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dao.PostDAO;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostTag;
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
    public static final List<String> TYPES = List.of("build", "history", "discussion", "lore", "guide", "vote", "news", "announcement","world");

    public List<String> writableTypes(CustomUserDetails user) {
        return TYPES.stream().filter(type -> switch (type) {
            case "world" -> user.hasPermission(Permission.WORLD_MANAGE);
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

    public List<PostTag> availableTags(CustomUserDetails user) {
        auth.requireOwnOrAll(user, Permission.POST_EDIT_OWN, Permission.POST_EDIT_ALL, true);
        return posts.availableTags(user.getUserId());
    }

    public List<String> availableColors() {
        return posts.availableColors();
    }

    public Page feed(int page, String type, String search, String sort) {
        return feed(page,type,search,sort,null);
    }

    public Page feed(int page, String type, String search, String sort, Long world) {
        if (world!=null && (world<1 || world>0xffff_ffffL)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (search.length() > 120 || type.length() > 50 || sort.length() > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return page(null, page, type, search, sort,world);
    }

    public Page drafts(CustomUserDetails user, int page) {
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        return page(user.getUserId(), page, "", "", "newest",null);
    }

    private Page page(Integer owner, int number, String type, String search, String sort, Long world) {
        int size = PageRequest.DEFAULT_SIZE;
        int current = Math.max(1, number);
        List<PostView> rows = posts.list(owner, size + 1, (long) (current - 1) * size, type, search, sort,world);
        return new Page(rows.stream().limit(size).toList(), current, rows.size() > size);
    }

    public PostView published(long id) {
        return find(id, null);
    }

    public boolean canUpdate(CustomUserDetails user, PostView post) {
        return canUpdatePublished(user, post.ownerId(), post.type());
    }

    public static boolean canUpdatePublished(CustomUserDetails user, int ownerId, String type) {
        if (user == null) return false;
        boolean owner = ownerId == user.getUserId();
        boolean all = user.hasPermission(Permission.POST_EDIT_ALL);
        if (type.equals("world")) return user.hasPermission(Permission.WORLD_MANAGE)
                && (all || user.hasPermission(Permission.POST_EDIT_OWN));
        if (!all && !(owner && user.hasPermission(Permission.POST_EDIT_OWN))) return false;
        return switch (type) {
            case "vote" -> false; // Never change a question after publication.
            case "build" -> user.hasPermission(Permission.BUILD_EDIT_ALL)
                    || (owner && user.hasPermission(Permission.BUILD_EDIT_OWN));
            case "news" -> user.hasPermission(Permission.POST_PUBLISH_NEWS);
            case "announcement" -> user.hasPermission(Permission.POST_PUBLISH_ANNOUNCEMENT);
            default -> TYPES.contains(type);
        };
    }

    public boolean canEditVoteEvent(CustomUserDetails user, PostView post) {
        if (user == null || !post.type().equals("vote") || !user.hasPermission(Permission.VOTE_VIEW)) return false;
        boolean owner = user.getUserId() == post.ownerId();
        return (user.hasPermission(Permission.POST_EDIT_ALL) || (owner && user.hasPermission(Permission.POST_EDIT_OWN)))
                && (user.hasPermission(Permission.VOTE_EDIT_ALL) || (owner && user.hasPermission(Permission.VOTE_EDIT_OWN)));
    }

    @Transactional
    public void updateVoteEvent(CustomUserDetails user, long id, long revision, java.time.LocalDateTime eventDate) {
        PostView post = published(id);
        if (!canEditVoteEvent(user,post)) throw new AccessDeniedException("Cannot edit this vote");
        if (!posts.updateVoteEvent(post,user.getUserId(),revision,eventDate))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    public boolean canRemove(CustomUserDetails user, PostView post) {
        if (post.type().equals("world") && (user==null || !user.hasPermission(Permission.WORLD_MANAGE))) return false;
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
        checkTimeline(form,post.type(),true);
        if (form.title().isBlank() || form.body().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (revision < 0 || !posts.updatePublished(user.getUserId(), post, revision, form)) return false;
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
        if (post.type().equals("world")) auth.requirePermission(user,Permission.WORLD_MANAGE);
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

    private void checkTimeline(PostForm form,String type,boolean publishing) {
        String problem = form.timelineError(type,publishing);
        if (problem!=null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,problem);
    }

    @Transactional
    public long create(CustomUserDetails user, String type, @Valid PostForm form) {
        auth.requirePermission(user, Permission.POST_CREATE);
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        if (!writableTypes(user).contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        checkTimeline(form,type,false);
        long id = posts.create(user.getUserId(), type, form);
        if (type.equals("vote")) polls.create(id);
        posts.writeDetails(id, user.getUserId(), type, form);
        log.info("Draft created postId={} userId={} type={}", id, user.getUserId(), type);
        return id;
    }

    @Transactional
    public boolean save(CustomUserDetails user, long id, long revision, @Valid PostForm form, boolean publish, PollDraft poll) {
        PostView draft = draft(user, id);
        checkTimeline(form,draft.type(),publish);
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
