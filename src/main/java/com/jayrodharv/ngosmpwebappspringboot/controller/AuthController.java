package com.jayrodharv.ngosmpwebappspringboot.controller;

import java.nio.charset.StandardCharsets;

import com.jayrodharv.ngosmpwebappspringboot.database.DatabaseExceptionTranslator;
import com.jayrodharv.ngosmpwebappspringboot.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {
    private final UserService userService;
    private final DatabaseExceptionTranslator translator;

    public record Registration(@NotBlank @Email @Size(max = 255) String email,
                               @NotBlank @Size(max = 50) String displayName,
                               @NotBlank @Size(min = 8) String password,
                               @NotBlank String confirmPassword) {}

    @GetMapping("/login")
    public String loginPage(@RequestParam(required = false) String error, Model model) {
        if (error != null) model.addAttribute("error", "Invalid email or password.");
        return "auth/login";
    }

    @GetMapping("/register")
    public String registerPage() {
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute Registration form, BindingResult errors,
                           Model model, RedirectAttributes redirect) {
        model.addAttribute("email", form.email());
        model.addAttribute("displayName", form.displayName());
        if (errors.hasErrors() || form.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            model.addAttribute("error", "Enter a valid email, a name up to 50 characters and a password of at least 8 characters (72 bytes maximum).");
            return "auth/register";
        }
        if (!form.password().equals(form.confirmPassword())) {
            model.addAttribute("error", "Passwords do not match.");
            return "auth/register";
        }
        try {
            Integer id = userService.register(form.email().strip(), form.displayName().strip(), form.password());
            log.info("Account registered userId={}", id);
        } catch (DataIntegrityViolationException ex) {
            model.addAttribute("error", translator.translate(ex).getMessage());
            return "auth/register";
        }
        redirect.addFlashAttribute("success", "Account created! Please log in.");
        return "redirect:/auth/login";
    }
}
