package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dto.image.ImageDisplayDTO;
import com.jayrodharv.ngosmpwebappspringboot.service.ImageService;
import java.io.IOException;
import lombok.AllArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Profile("legacy")
@RestController
@RequestMapping("/api/images")
@AllArgsConstructor
public class ImageRestController {

    private final ImageService imageService;

    @PostMapping("/upload")
    public ImageDisplayDTO upload(
            @RequestParam MultipartFile file,
            @AuthenticationPrincipal CustomUserDetails actingUser) throws IOException {
        return imageService.uploadImage(actingUser.getUserId(), file);
    }
}