package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@RequestMapping("/votes")
public class PollController {
    private final PollService polls;

    @GetMapping
    @PreAuthorize("isAnonymous() or hasAuthority('VOTE_VIEW')")
    public String list(@RequestParam(defaultValue = "active") String tab, @RequestParam(defaultValue = "1") int page,
                       @AuthenticationPrincipal CustomUserDetails user, Model model) {
        if (tab.equals("drafts") && user == null) return "redirect:/auth/login";
        if (tab.equals("drafts") && (!user.hasPermission(Permission.POST_EDIT_OWN) || !user.hasPermission(Permission.VOTE_EDIT_OWN))) {
            throw new org.springframework.security.access.AccessDeniedException("Draft access denied");
        }
        model.addAttribute("tab", tab);
        model.addAttribute("polls", polls.list(tab, page, user == null ? null : user.getUserId()));
        return "poll/list";
    }

    @PostMapping("/{id}/{action:cast|retract}")
    @PreAuthorize("hasAuthority('VOTE_CAST') and hasAuthority('VOTE_VIEW')")
    public String cast(@PathVariable long id, @PathVariable String action, @RequestParam int round,
                       @RequestParam(name = "option", required = false) List<Long> options,
                       @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes flash) {
        boolean retract = action.equals("retract");
        polls.cast(id, round, user.getUserId(), options == null ? List.of() : options, retract);
        flash.addFlashAttribute("success", retract ? "Vote withdrawn." : "Your vote was recorded.");
        return "redirect:/posts/" + id + "#ballot";
    }

    @PostMapping("/{id}/{action:close|restart}")
    @PreAuthorize("hasAuthority('VOTE_VIEW')")
    public String manage(@PathVariable long id, @PathVariable String action, @RequestParam int round,
                         @RequestParam(defaultValue = "false") boolean confirm,
                         @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes flash) {
        boolean restart = action.equals("restart");
        polls.manage(id, round, user, restart, confirm);
        flash.addFlashAttribute("success", restart ? "A new round is open." : "Voting closed. Results are public.");
        return "redirect:/posts/" + id + "#ballot";
    }
}
