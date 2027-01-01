package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/tags")
@PreAuthorize("hasAuthority('TAG_EDIT_ALL')")
@RequiredArgsConstructor
public class TagManagementController {
    private final TagManagement tags;
    private final PostService posts;

    @GetMapping
    public String list(@RequestParam(defaultValue="") String q, Model model) {
        model.addAttribute("q",q);
        model.addAttribute("items",tags.list(q.strip()));
        model.addAttribute("freeColors",String.join(",",posts.availableColors()));
        return "admin/tags";
    }

    @PostMapping("/{id}")
    public String edit(@AuthenticationPrincipal CustomUserDetails actor, @PathVariable long id,
                       @RequestParam long revision, @RequestParam String name, @RequestParam String color,
                       @RequestParam(defaultValue="") String description, RedirectAttributes flash) {
        try {
            tags.edit(actor.getUserId(),id,revision,name.strip(),description.strip(),color);
            flash.addFlashAttribute("success","Updated #"+name.strip()+".");
        } catch (DuplicateKeyException e) {
            flash.addFlashAttribute("error","That tag name is unavailable. Choose another name.");
        } catch (TagManagement.InvalidEdit e) {
            flash.addFlashAttribute("error",e.getMessage());
        }
        return "redirect:/admin/tags";
    }
}
