package com.jayrodharv.ngosmpwebappspringboot.profile;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.admin.AdminController;
import com.jayrodharv.ngosmpwebappspringboot.controller.AuthController;
import com.jayrodharv.ngosmpwebappspringboot.controller.HomeController;
import com.jayrodharv.ngosmpwebappspringboot.controller.PostController;
import com.jayrodharv.ngosmpwebappspringboot.controller.PollController;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Read current public details instead of a stale name from the login session. */
@ControllerAdvice(assignableTypes = {PollController.class, AdminController.class, AuthController.class, HomeController.class, PostController.class, ProfileController.class})
@RequiredArgsConstructor
public class ViewerAdvice {
    private final ProfileService profiles;

    @ModelAttribute("viewer")
    public ProfileService.Player viewer(@AuthenticationPrincipal CustomUserDetails user) {
        return user == null ? null : profiles.player(user.getUserId());
    }
}
