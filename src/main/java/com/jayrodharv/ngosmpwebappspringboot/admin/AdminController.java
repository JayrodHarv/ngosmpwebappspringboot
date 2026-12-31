package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {
    private final AdminQueries queries;
    private final AccessManagement access;

    @GetMapping({"", "/"})
    public String dashboard(@AuthenticationPrincipal CustomUserDetails actor, Model model) {
        model.addAttribute("stats", queries.overview());
        model.addAttribute("manageUploads", AdminQueries.admin(actor));
        model.addAttribute("posts", queries.recentPosts());
        if (actor.hasPermission(Permission.AUDIT_VIEW)) model.addAttribute("activity", queries.activity());
        return "admin/dashboard";
    }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USER_LIST_VIEW')")
    public String users(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "1") int page, Model model) {
        int current = Math.max(1, page);
        var players = queries.players(q.strip(), current);
        model.addAttribute("players", players.stream().limit(25).toList());
        model.addAttribute("hasNext", players.size() > 25);
        model.addAttribute("page", current);
        model.addAttribute("q", q);
        return "admin/users";
    }

    @GetMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USER_LIST_VIEW')")
    public String user(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor, Model model) {
        model.addAttribute("player", queries.player(id));
        boolean admin = AdminQueries.admin(actor);
        model.addAttribute("editable", actor.getUserId() != id && (admin || !queries.staff(id)));
        if (actor.hasPermission(Permission.ROLE_VIEW)) {
            var roles = queries.roles();
            model.addAttribute("roles", roles);
            model.addAttribute("assigned", queries.memberships(id));
            model.addAttribute("assignable", admin ? roles.stream().map(AdminQueries.Role::id).toList()
                    : queries.communityRoles(actor));
        }
        if (actor.hasPermission(Permission.PERMISSION_VIEW)) {
            model.addAttribute("rules", queries.rules(id, null));
            model.addAttribute("delegable", queries.delegable(actor));
        }
        return "admin/user";
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('ROLE_VIEW')")
    public String roles(Model model) {
        model.addAttribute("roles", queries.roles());
        return "admin/roles";
    }

    @GetMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('ROLE_VIEW')")
    public String role(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor, Model model) {
        var role = queries.role(id);
        model.addAttribute("role", role);
        model.addAttribute("editable", queries.manageable(actor, role));
        if (actor.hasPermission(Permission.PERMISSION_VIEW)) {
            model.addAttribute("rules", queries.rules(null, id));
            model.addAttribute("delegable", queries.delegable(actor));
        }
        return "admin/role";
    }

    @PostMapping({"/roles", "/roles/{id}"})
    public String saveRole(@PathVariable(required = false) Integer id, @AuthenticationPrincipal CustomUserDetails actor,
                           @RequestParam String name, @RequestParam String description,
                           @RequestParam(defaultValue = "#478D55") String color, RedirectAttributes flash) {
        try {
            int saved = access.saveRole(actor, id, name.strip(), description.strip(), color);
            return saved(flash, "roles", saved);
        } catch (DuplicateKeyException ex) {
            flash.addFlashAttribute("error", "That role name is already taken.");
            return "redirect:/admin/roles" + (id == null ? "" : "/" + id);
        }
    }

    @PostMapping("/roles/{id}/delete")
    public String delete(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor, RedirectAttributes flash) {
        if (!access.deleteRole(actor, id)) {
            flash.addFlashAttribute("error", "Remove this role from its players first.");
            return "redirect:/admin/roles/" + id;
        }
        flash.addFlashAttribute("success", "Role deleted.");
        return "redirect:/admin/roles";
    }

    @PostMapping("/roles/{id}/permissions")
    public String roleRule(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor,
                           @RequestParam Permission permission, @RequestParam AccessManagement.Action action,
                           RedirectAttributes flash) {
        access.rolePermission(actor, id, permission, action);
        return saved(flash, "roles", id);
    }

    @PostMapping("/users/{id}/roles")
    public String membership(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor,
                             @RequestParam int roleId, @RequestParam AccessManagement.Action action,
                             RedirectAttributes flash) {
        access.membership(actor, id, roleId, action);
        return saved(flash, "users", id);
    }

    @PostMapping("/users/{id}/permissions")
    public String override(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor,
                           @RequestParam Permission permission, @RequestParam AccessManagement.Effect effect,
                           RedirectAttributes flash) {
        access.override(actor, id, permission, effect);
        return saved(flash, "users", id);
    }

    @PostMapping("/users/{id}/status")
    public String status(@PathVariable int id, @AuthenticationPrincipal CustomUserDetails actor,
                         @RequestParam AccessManagement.Status status, RedirectAttributes flash) {
        access.status(actor, id, status);
        return saved(flash, "users", id);
    }

    private String saved(RedirectAttributes flash, String section, int id) {
        flash.addFlashAttribute("success", "Changes saved. Access updates on the next request.");
        return "redirect:/admin/" + section + "/" + id;
    }
}
