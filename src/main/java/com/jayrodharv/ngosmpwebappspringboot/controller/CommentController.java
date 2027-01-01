package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.service.CommentService;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@RequestMapping("/posts/{post}")
public class CommentController {
    private final CommentService comments;
    private final MediaService media;

    @PostMapping("/comments")
    @PreAuthorize("hasAuthority('COMMENT_CREATE')")
    public String add(@PathVariable long post, @AuthenticationPrincipal CustomUserDetails user,
                      @RequestParam(required = false) Long parentId, @RequestParam String body,
                      @RequestParam(defaultValue = "1") int page,
                      @RequestParam(required = false) List<MultipartFile> files,
                      RedirectAttributes flash) {
        String text = normalize(body);
        if (parentId == null) page = 1;
        if (!valid(text, flash)) return location(post, page, "comments");
        List<MultipartFile> uploads = files == null ? List.of() : files.stream().filter(f -> !f.isEmpty()).toList();
        if (!uploads.isEmpty() && !user.hasPermission(Permission.IMAGE_CREATE)) throw new AccessDeniedException("Upload denied");
        if (uploads.size() > 4 || uploads.stream().mapToLong(MultipartFile::getSize).sum() > 50L * 1024 * 1024) {
            flash.addFlashAttribute("commentError", "Choose up to four files totaling 50 MB or less.");
            return location(post, page, "comments");
        }
        try (var batch = media.prepare(uploads)) {
            long id = comments.add(post, user.getUserId(), parentId, text, batch);
            return location(post, page, "comment-" + id);
        } catch (ResponseStatusException failure) {
            if (failure.getStatusCode().value() != 415) throw failure;
            flash.addFlashAttribute("commentError", "Unsupported media. Choose JPEG, PNG, WebP, MP4, MOV or WebM.");
            return location(post, page, "comments");
        }
    }

    @PostMapping({"/like", "/comments/{id}/like"})
    public String like(@PathVariable long post, @PathVariable(required = false) Long id,
                       @AuthenticationPrincipal CustomUserDetails user, @RequestParam boolean liked,
                       @RequestParam(defaultValue = "1") int page) {
        comments.like(post, id, user.getUserId(), liked);
        return location(post, page, id == null ? "post-like" : "comment-" + id);
    }

    @PostMapping(value = {"/like", "/comments/{id}/like"}, params = "inline")
    @ResponseBody
    public long likeInline(@PathVariable long post, @PathVariable(required = false) Long id,
                           @AuthenticationPrincipal CustomUserDetails user, @RequestParam boolean liked) {
        return comments.like(post, id, user.getUserId(), liked);
    }

    @PostMapping("/comments/{id}/edit")
    @PreAuthorize("hasAuthority('COMMENT_EDIT_OWN')")
    public String edit(@PathVariable long post, @PathVariable long id, @AuthenticationPrincipal CustomUserDetails user,
                       @RequestParam String body, @RequestParam(defaultValue = "1") int page, RedirectAttributes flash) {
        String text = normalize(body);
        if (!valid(text, flash)) return location(post, page, "comments");
        comments.edit(post, id, user.getUserId(), text);
        return location(post, page, "comment-" + id);
    }

    @PostMapping("/comments/{id}/delete")
    @PreAuthorize("hasAuthority('COMMENT_DELETE_OWN')")
    public String delete(@PathVariable long post, @PathVariable long id, @AuthenticationPrincipal CustomUserDetails user,
                         @RequestParam(defaultValue = "1") int page) {
        comments.delete(post, id, user.getUserId());
        return location(post, page, "comments");
    }

    private String normalize(String body) {
        return body.replace("\r\n", "\n").strip();
    }

    private boolean valid(String text, RedirectAttributes flash) {
        if (!text.isBlank() && text.length() <= 2000) return true;
        flash.addFlashAttribute("commentError", "Enter a comment between 1 and 2,000 characters.");
        return false;
    }

    private String location(long post, int page, String anchor) {
        return "redirect:/posts/" + post + (page > 1 ? "?commentPage=" + page : "") + "#" + anchor;
    }
}
