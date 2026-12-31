package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/admin/uploads")
@RequiredArgsConstructor
public class UploadController {
    private final JdbcTemplate jdbc;
    private final MediaService media;
    private final UserService users;

    private void requireAdmin(CustomUserDetails session) {
        var actor = users.refresh(session);
        if (!AdminQueries.admin(actor) || !actor.hasPermission(Permission.ADMIN_DASHBOARD))
            throw new AccessDeniedException("Administrator required");
    }

    @GetMapping
    public String library(@AuthenticationPrincipal CustomUserDetails actor, Model model,
                          @RequestParam(defaultValue = "") String q,
                          @RequestParam(defaultValue = "false") boolean blocked,
                          @RequestParam(defaultValue = "1") int page) {
        requireAdmin(actor);
        page = Math.max(1, page);
        q = q.strip();
        var files = jdbc.queryForList("""
                SELECT f.file_id, f.name, f.mime_type, f.created_at, f.created_by, f.blocked,
                       ROUND(f.size_bytes/1024,1) AS kib, f.path,
                       (SELECT GROUP_CONCAT(post_id) FROM post_file WHERE file_id=f.file_id) AS posts,
                       (SELECT COUNT(*) FROM user WHERE pfp_image_id=f.file_id) AS portraits
                FROM file f WHERE (NOT ? OR f.blocked)
                  AND (LOCATE(?, f.name)>0 OR LOCATE(?, f.hash)>0 OR CAST(f.file_id AS CHAR)=?)
                ORDER BY f.file_id DESC LIMIT 25 OFFSET ?
                """, blocked, q, q, q, (page - 1L) * 24);
        model.addAttribute("files", files.stream().limit(24).toList());
        model.addAttribute("more", files.size() > 24);
        model.addAttribute("page", page);
        model.addAttribute("q", q);
        model.addAttribute("blocked", blocked);
        return "admin/uploads";
    }

    @GetMapping("/{id}")
    public ResponseEntity<Resource> preview(@AuthenticationPrincipal CustomUserDetails actor, @PathVariable long id) {
        requireAdmin(actor);
        var file = media.preview(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.mime())).body(file.resource());
    }

    @PostMapping("/{id}")
    @Transactional
    public String moderate(@AuthenticationPrincipal CustomUserDetails actor, @PathVariable long id,
                           @RequestParam boolean block) {
        requireAdmin(actor);
        if (jdbc.update("UPDATE file SET blocked=? WHERE file_id=? AND blocked<>?", block, id, block) != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("""
                INSERT INTO audit_log(table_name,action_type,record_id,changed_by,new_values)
                VALUES ('file','UPDATE',?,?,JSON_OBJECT('event',?))
                """, id, actor.getUserId(), block ? "Upload blocked" : "Upload restored");
        return "redirect:/admin/uploads";
    }
}
