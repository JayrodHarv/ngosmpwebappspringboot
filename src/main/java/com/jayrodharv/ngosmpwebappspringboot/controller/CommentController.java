package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.service.CommentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@RequestMapping("/posts/{post}/comments")
public class CommentController {
    private final CommentService comments;

    @PostMapping
    @PreAuthorize("hasAuthority('COMMENT_CREATE')")
    public String add(@PathVariable long post, @AuthenticationPrincipal CustomUserDetails user,
                      @RequestParam(required = false) Long parentId, @RequestParam String body,
                      RedirectAttributes flash) {
        String text = normalize(body);
        if (!valid(text, flash)) return location(post, 1, "comments");
        long id = comments.add(post, user.getUserId(), parentId, text);
        return location(post, 1, "comment-" + id);
    }

    @PostMapping("/{id}/edit")
    @PreAuthorize("hasAuthority('COMMENT_EDIT_OWN')")
    public String edit(@PathVariable long post, @PathVariable long id, @AuthenticationPrincipal CustomUserDetails user,
                       @RequestParam String body, @RequestParam(defaultValue = "1") int page, RedirectAttributes flash) {
        String text = normalize(body);
        if (!valid(text, flash)) return location(post, page, "comments");
        comments.edit(post, id, user.getUserId(), text);
        return location(post, page, "comment-" + id);
    }

    @PostMapping("/{id}/delete")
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
