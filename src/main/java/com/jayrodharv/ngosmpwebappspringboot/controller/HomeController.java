package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequiredArgsConstructor
public class HomeController {
    private final PostService posts;
    private final MediaService media;

    @GetMapping("/")
    public String home(Model model) {
        PostService.Page latest = posts.feed(1, "", "", "newest");
        model.addAttribute("posts", latest);
        model.addAttribute("covers", media.forPosts(latest.items().stream().map(PostView::id).toList()));
        return "home";
    }

    @GetMapping("/feed")
    public String feed(@RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "") String q,
                       @RequestParam(defaultValue = "") String type,
                       @RequestParam(defaultValue = "newest") String sort, Model model) {
        PostService.Page results = posts.feed(page, type, q.strip(), sort);
        model.addAttribute("posts", results);
        model.addAttribute("covers", media.forPosts(results.items().stream().map(PostView::id).toList()));
        model.addAttribute("types", PostService.TYPES);
        model.addAttribute("popular", posts.popular());
        model.addAttribute("q", q);
        model.addAttribute("type", type);
        model.addAttribute("sort", sort);
        model.addAttribute("drafts", false);
        return "feed";
    }
}
