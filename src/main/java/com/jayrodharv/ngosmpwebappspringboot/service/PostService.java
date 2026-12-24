package com.jayrodharv.ngosmpwebappspringboot.service;

import java.util.List;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dao.PostDAO;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.pagination.PageRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

@Service
@Validated
@RequiredArgsConstructor
@Slf4j
public class PostService {
    public static final List<String> TYPES = List.of("build", "history", "discussion", "lore", "guide");
    private final PostDAO posts;
    private final AuthorizationService auth;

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

    public PostView draft(CustomUserDetails user, long id) {
        auth.requirePermission(user, Permission.POST_EDIT_OWN);
        PostView post = find(id, user.getUserId());
        requireSupported(post.type());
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
        requireSupported(type);
        long id = posts.create(user.getUserId(), type, form);
        posts.writeDetails(id, user.getUserId(), type, form);
        log.info("Draft created postId={} userId={} type={}", id, user.getUserId(), type);
        return id;
    }

    @Transactional
    public boolean save(CustomUserDetails user, long id, long revision, @Valid PostForm form, boolean publish) {
        PostView draft = draft(user, id);
        if (publish) {
            auth.requirePermission(user, Permission.POST_CREATE);
            if (form.title().isBlank() || form.body().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }
        if (revision < 0 || !posts.save(user.getUserId(), id, revision, form, publish)) {
            return false;
        }
        posts.writeDetails(id, user.getUserId(), draft.type(), form);
        log.info("Post {} postId={} userId={}", publish ? "published" : "saved", id, user.getUserId());
        return true;
    }
}