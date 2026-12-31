package com.jayrodharv.ngosmpwebappspringboot.profile;

import java.io.IOException;
import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@Slf4j
public class ProfileController {
    private final ProfileService profiles;

    @GetMapping("/players/{id:[0-9]+}")
    public String show(@PathVariable int id, Model model) {
        model.addAttribute("player", profiles.player(id));
        model.addAttribute("recent", profiles.recentPosts(id));
        return "profile/show";
    }

    @GetMapping("/profile/edit")
    @PreAuthorize("hasAuthority('USER_EDIT_OWN')")
    public String edit(@ModelAttribute("viewer") ProfileService.Player player, Model model) {
        model.addAttribute("player", player);
        model.addAttribute("form", new ProfileForm(player.displayName(), player.minecraftName(), player.bio(),
                player.banner(), false));
        return "profile/edit";
    }

    @PostMapping("/profile/edit")
    @PreAuthorize("hasAuthority('USER_EDIT_OWN')")
    public String save(@AuthenticationPrincipal CustomUserDetails user, @Valid @ModelAttribute("form") ProfileForm form,
                       BindingResult errors, @RequestParam(required = false) MultipartFile picture,
                       Model model, RedirectAttributes flash) {
        int owner = user.getUserId();
        byte[] portrait = null;
        if (picture != null && !picture.isEmpty()) {
            if (form.removePicture()) {
                errors.reject("picture", "Choose a new picture or remove the current one, not both.");
            } else {
                try {
                    portrait = Portrait.normalize(picture);
                } catch (IOException | IllegalArgumentException ex) {
                    errors.reject("picture", "Choose a valid PNG or JPEG up to 5 MB and 16 megapixels.");
                }
            }
        }
        if (!errors.hasErrors()) {
            try {
                profiles.update(owner, form, portrait);
                log.info("Profile updated userId={} pictureChanged={}", owner, portrait != null || form.removePicture());
                flash.addFlashAttribute("success", "Profile saved.");
                return "redirect:/players/" + owner;
            } catch (DuplicateKeyException ex) {
                errors.rejectValue("displayName", "taken", "That display name is already in use.");
            }
        }
        model.addAttribute("player", model.getAttribute("viewer"));
        return "profile/edit";
    }

    @PostMapping("/profile/picture")
    @PreAuthorize("hasAuthority('USER_EDIT_OWN')")
    public String picture(@AuthenticationPrincipal CustomUserDetails user,
                          @RequestParam(required = false) MultipartFile picture,
                          @RequestParam(defaultValue = "false") boolean removePicture,
                          RedirectAttributes flash) {
        int owner = user.getUserId();
        boolean supplied = picture != null && !picture.isEmpty();
        if (removePicture == supplied) {
            flash.addFlashAttribute("error", "Select a picture or choose Remove picture.");
        } else {
            try {
                profiles.updatePicture(owner, removePicture ? null : Portrait.normalize(picture));
                flash.addFlashAttribute("success", removePicture ? "Picture removed." : "Profile picture updated.");
            } catch (IOException | IllegalArgumentException ex) {
                flash.addFlashAttribute("error", "Choose a valid PNG or JPEG up to 5 MB and 16 megapixels.");
            }
        }
        return "redirect:/players/" + owner;
    }
}
