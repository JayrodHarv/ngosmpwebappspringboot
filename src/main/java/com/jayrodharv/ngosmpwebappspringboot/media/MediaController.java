package com.jayrodharv.ngosmpwebappspringboot.media;

import java.util.List;
import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class MediaController {
    private final MediaService media;

    @GetMapping("/players/{id:[0-9]+}/avatar")
    public ResponseEntity<Resource> avatar(@PathVariable int id) {
        var file = media.portrait(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.mime())).body(file.resource());
    }

    @PreAuthorize("hasAnyAuthority('POST_EDIT_OWN','POST_EDIT_ALL') and hasAuthority('IMAGE_CREATE')")
    @PostMapping(value = "/posts/{postId}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public List<Attachment> add(@PathVariable long postId, @RequestPart("file") MultipartFile file,
                                @AuthenticationPrincipal CustomUserDetails user) {
        return media.add(postId, user, file);
    }

    @PreAuthorize("hasAnyAuthority('POST_EDIT_OWN','POST_EDIT_ALL')")
    @PostMapping("/posts/{postId}/media/{fileId}/{action}")
    public List<Attachment> action(@PathVariable long postId, @PathVariable long fileId,
                                   @PathVariable String action, @AuthenticationPrincipal CustomUserDetails user) {
        return media.action(postId, fileId, action, user);
    }

    @GetMapping("/media/{postId}/{fileId}")
    public ResponseEntity<Resource> get(@PathVariable long postId, @PathVariable long fileId,
                                        @AuthenticationPrincipal CustomUserDetails user) {
        var file = media.file(postId, fileId, user == null ? null : user.getUserId());
        // A seekable resource lets Spring MVC serve byte ranges for video players.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.mime())).body(file.resource());
    }

    @GetMapping("/media/{postId}/comments/{message}/{fileId}")
    public ResponseEntity<Resource> comment(@PathVariable long postId, @PathVariable long message, @PathVariable long fileId) {
        var file = media.commentFile(postId, message, fileId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.mime())).body(file.resource());
    }
}
