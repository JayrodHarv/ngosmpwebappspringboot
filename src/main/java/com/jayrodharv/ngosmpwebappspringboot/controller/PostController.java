package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/posts")
@RequiredArgsConstructor
public class PostController {
    private final PostService posts;
    private final MediaService media;

    @GetMapping("/{id:[0-9]+}")
    public String detail(@PathVariable long id, @AuthenticationPrincipal CustomUserDetails user, Model model) {
        PostView post = posts.published(id);
        model.addAttribute("post", post);
        model.addAttribute("canManage", user != null && user.getUserId() == post.ownerId()
                && user.hasPermission(com.jayrodharv.ngosmpwebappspringboot.model.Permission.POST_EDIT_OWN));
        model.addAttribute("attachments", media.forPosts(List.of(id)).getOrDefault(id, List.of()));
        return "post/detail";
    }

    @GetMapping("/drafts")
    public String drafts(@AuthenticationPrincipal CustomUserDetails user,
                         @RequestParam(defaultValue = "1") int page, Model model) {
        var drafts = posts.drafts(user, page);
        model.addAttribute("posts", drafts);
        model.addAttribute("covers", media.forPosts(drafts.items().stream().map(PostView::id).toList()));
        model.addAttribute("drafts", true);
        return "feed";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('POST_CREATE') and hasAuthority('POST_EDIT_OWN')")
    public String start(Model model) {
        model.addAttribute("form", new PostForm("", "", "", null, null, null, null));
        model.addAttribute("types", PostService.TYPES);
        return "post/form";
    }

    @PostMapping
    public String create(@AuthenticationPrincipal CustomUserDetails user, @RequestParam String type,
                         @Valid @ModelAttribute("form") PostForm form, BindingResult errors,
                         Model model, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            model.addAttribute("types", PostService.TYPES);
            model.addAttribute("selectedType", type);
            return "post/form";
        }
        long id = posts.create(user, type, form);
        redirect.addFlashAttribute("created", true);
        return "redirect:/posts/" + id + "/edit";
    }

    @GetMapping("/{id}/edit")
    public String edit(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, Model model) {
        PostView draft = posts.draft(user, id);
        model.addAttribute("draft", draft);
        model.addAttribute("form", draft.form());
        model.addAttribute("revision", draft.revision());
        model.addAttribute("attachments", media.forPosts(List.of(id)).getOrDefault(id, List.of()));
        return "post/form";
    }

    @PostMapping("/{id}/{action:edit|publish}")
    public String save(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id,
                       @PathVariable String action, @RequestParam long revision,
                       @Valid @ModelAttribute("form") PostForm form, BindingResult errors,
                       Model model, RedirectAttributes redirect, HttpServletResponse response) {
        boolean publish = action.equals("publish");
        if (publish && form.title().isBlank()) {
            errors.rejectValue("title", "required", "Add a title before publishing.");
        }
        if (publish && form.body().isBlank()) {
            errors.rejectValue("body", "required", "Add a story before publishing.");
        }
        if (errors.hasErrors()) {
            model.addAttribute("draft", posts.draft(user, id));
            model.addAttribute("revision", revision);
            model.addAttribute("attachments", media.forPosts(List.of(id)).getOrDefault(id, List.of()));
            return "post/form";
        }
        if (!posts.save(user, id, revision, form, publish)) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("conflict", true);
            model.addAttribute("id", id);
            return "post/form";
        }
        redirect.addFlashAttribute("success", publish ? "Post published." : "Draft saved.");
        return "redirect:/posts/" + id + (publish ? "" : "/edit");
    }
}