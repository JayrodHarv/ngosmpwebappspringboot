package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.dao.TimelineDAO;
import com.jayrodharv.ngosmpwebappspringboot.dao.PostDAO.ColorUnavailable;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import com.jayrodharv.ngosmpwebappspringboot.service.CommentService;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import java.util.List;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollDraft;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollService;
import org.springframework.util.MultiValueMap;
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
    private final TimelineDAO timeline;
    private final MediaService media;
    private final CommentService comments;
    private final PollService polls;

    @InitBinder("form")
    void bindPost(org.springframework.web.bind.WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
        binder.setAutoGrowCollectionLimit(100);
        binder.addValidators(org.springframework.validation.Validator.forType(PostForm.class, (form, errors) -> {
            var date = form.eventDate();
            if (date != null && (date.getYear()<1000 || date.getYear()>9999 || date.getSecond()!=0 || date.getNano()!=0))
                errors.rejectValue("eventDate","invalid","Use a four-digit year and a time in hours and minutes.");
        }));
    }

    @GetMapping("/{id:[0-9]+}")
    public String detail(@PathVariable long id, @RequestParam(defaultValue = "1") int commentPage,
                         @AuthenticationPrincipal CustomUserDetails user, Model model) {
        PostView post = posts.published(id);
        model.addAttribute("post", post);
        model.addAttribute("comments", comments.page(post, commentPage, user == null ? null : user.getUserId()));
        model.addAttribute("canManage", posts.canUpdate(user, post));
        model.addAttribute("canRemove", posts.canRemove(user, post));
        var files = media.forPosts(List.of(id)).getOrDefault(id, List.of());
        if (post.type().equals("world")) {
            model.addAttribute("periods",timeline.periods(id));
            model.addAttribute("worldPosts",timeline.entries(id,user==null || user.hasPermission(Permission.VOTE_VIEW)));
            var banner = files.stream().filter(f->f.mime().startsWith("image/")).findFirst().orElse(null);
            model.addAttribute("banner",banner);
            model.addAttribute("gallery",files.stream().filter(f->f!=banner).toList());
        }
        if (post.type().equals("vote")) {
            if (user != null && !user.hasPermission(Permission.VOTE_VIEW)) {
                throw new org.springframework.security.access.AccessDeniedException("Vote access denied");
            }
            var ballot = polls.ballot(id, user == null ? null : user.getUserId());
            model.addAttribute("ballot", ballot);
            if (posts.canEditVoteEvent(user,post)) model.addAttribute("form",post.form(null));
            model.addAttribute("managePoll", user != null && (user.hasPermission(Permission.VOTE_EDIT_ALL)
                    || (user.getUserId() == post.ownerId() && user.hasPermission(Permission.VOTE_EDIT_OWN))));
            var used = ballot.options().stream().flatMap(option -> option.images().stream()).toList();
            files = files.stream().filter(file -> !used.contains(file.id())).toList();
        }
        model.addAttribute("attachments", files);
        return "post/detail";
    }

    @PostMapping("/{id}/vote-event")
    public String voteEvent(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id,
                            @RequestParam long revision, @Valid @ModelAttribute("form") PostForm form,
                            BindingResult errors, RedirectAttributes flash) {
        if (errors.hasErrors()) {
            flash.addFlashAttribute("error","Check the event date and time.");
        } else {
            posts.updateVoteEvent(user,id,revision,form.eventDate());
            flash.addFlashAttribute("success","Event time saved.");
        }
        return "redirect:/posts/"+id;
    }

    @GetMapping("/{id}/update")
    public String updateForm(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, Model model) {
        PostView post = posts.editablePublished(user, id);
        model.addAttribute("post", post);
        editor(model,post,user);
        model.addAttribute("revision", post.revision());
        return "post/update";
    }

    @PostMapping("/{id}/update")
    public String update(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id,
                         @RequestParam long revision, @Valid @ModelAttribute("form") PostForm form,
                         BindingResult errors, Model model, RedirectAttributes flash, HttpServletResponse response) {
        PostView post = posts.editablePublished(user,id);
        validatePublished(form, errors);
        validateTimeline(form,errors,post.type(),true);
        if (!errors.hasErrors()) {
            try {
                if (posts.updatePublished(user, id, revision, form)) {
                    flash.addFlashAttribute("success", "Changes saved.");
                    return "redirect:/posts/" + id;
                }
                response.setStatus(HttpServletResponse.SC_CONFLICT);
                model.addAttribute("conflict", true);
            } catch (ColorUnavailable e) {
                errors.rejectValue(e.field,"unavailable",e.getMessage());
            }
        }
        model.addAttribute("post", post);
        editorOptions(model,user);
        model.addAttribute("revision", revision);
        return "post/update";
    }

    @PostMapping("/{id}/{action:delete|discard}")
    public String remove(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id,
                         @PathVariable String action, @RequestParam long revision, RedirectAttributes flash) {
        boolean draft = action.equals("discard");
        posts.remove(user, id, revision, draft);
        flash.addFlashAttribute("success", draft ? "Draft discarded." : "Post removed.");
        return draft ? "redirect:/posts/drafts" : "redirect:/feed";
    }

    private void validatePublished(PostForm form, BindingResult errors) {
        if (form == null) return; // Constructor binding already reported invalid fields.
        if (form.title().isBlank()) errors.rejectValue("title", "required", "Add a title before publishing.");
        if (form.body().isBlank()) errors.rejectValue("body", "required", "Add a story before publishing.");
    }

    private void editorOptions(Model model, CustomUserDetails user) {
        model.addAttribute("worlds",timeline.choices());
        model.addAttribute("tagOptions",posts.availableTags(user));
        model.addAttribute("freeColors", String.join(",",posts.availableColors()));
    }

    private void editor(Model model, PostView post, CustomUserDetails user) {
        editorOptions(model,user);
        model.addAttribute("form",post.form(post.type().equals("world") ? timeline.periods(post.id()) : null));
    }

    private void validateTimeline(PostForm form,BindingResult errors,String type,boolean publishing) {
        if (errors.hasErrors()) return;
        String message = form.timelineError(type,publishing);
        if (message!=null) errors.rejectValue("periods","invalid",message);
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
    public String start(@AuthenticationPrincipal CustomUserDetails user, @RequestParam(defaultValue = "") String type,
                        @RequestParam(required=false) Long worldId, Model model) {
        model.addAttribute("selectedType", type);
        model.addAttribute("form", new PostForm("", "", "", null, null, null, null,worldId,null,null,null,null));
        model.addAttribute("worlds",timeline.choices());
        model.addAttribute("types", posts.writableTypes(user));
        return "post/form";
    }

    @PostMapping
    public String create(@AuthenticationPrincipal CustomUserDetails user, @RequestParam String type,
                         @Valid @ModelAttribute("form") PostForm form, BindingResult errors,
                         Model model, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            model.addAttribute("worlds",timeline.choices());
            model.addAttribute("types", posts.writableTypes(user));
            model.addAttribute("selectedType", type);
            return "post/form";
        }
        long id;
        try {
            id = posts.create(user, type, form);
        } catch (ColorUnavailable e) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,e.getMessage());
        }
        redirect.addFlashAttribute("created", true);
        return "redirect:/posts/" + id + "/edit";
    }

    @GetMapping("/{id}/edit")
    public String edit(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, Model model) {
        PostView draft = posts.draft(user, id);
        model.addAttribute("draft", draft);
        if (draft.type().equals("vote")) model.addAttribute("pollDraft", polls.draft(id, user.getUserId()));
        editor(model,draft,user);
        model.addAttribute("revision", draft.revision());
        model.addAttribute("attachments", media.forPosts(List.of(id)).getOrDefault(id, List.of()));
        return "post/form";
    }

    @PostMapping("/{id}/{action:edit|publish}")
    public String save(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id,
                       @PathVariable String action, @RequestParam long revision,
                       @RequestParam MultiValueMap<String,String> fields, @Valid @ModelAttribute("form") PostForm form, BindingResult errors,
                       Model model, RedirectAttributes redirect, HttpServletResponse response) {
        boolean publish = action.equals("publish");
        if (publish) validatePublished(form, errors);
        PostView draft = posts.draft(user, id);
        validateTimeline(form,errors,draft.type(),publish);
        PollDraft poll = null;
        boolean saved = false;
        try {
            if (draft.type().equals("vote")) poll = PollDraft.from(fields);
            if (!errors.hasErrors()) saved = posts.save(user, id, revision, form, publish, poll);
        } catch (PollDraft.Invalid failure) {
            model.addAttribute("pollError", failure.getMessage());
        } catch (ColorUnavailable e) {
            errors.rejectValue(e.field,"unavailable",e.getMessage());
        }
        if (errors.hasErrors() || model.containsAttribute("pollError")) {
            editorOptions(model,user);
            model.addAttribute("draft", draft);
            if (draft.type().equals("vote")) {
                model.addAttribute("pollDraft", poll != null ? poll : polls.draft(id, user.getUserId()));
            }
            model.addAttribute("revision", revision);
            model.addAttribute("attachments", media.forPosts(List.of(id)).getOrDefault(id, List.of()));
            return "post/form";
        }
        if (!saved) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("conflict", true);
            model.addAttribute("id", id);
            return "post/form";
        }
        redirect.addFlashAttribute("success", publish ? "Post published." : "Draft saved.");
        return "redirect:/posts/" + id + (publish ? "" : "/edit");
    }
}
