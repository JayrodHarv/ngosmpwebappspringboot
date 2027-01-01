package com.jayrodharv.ngosmpwebappspringboot.controller;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.dao.TimelineDAO;
import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.poll.PollService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import com.jayrodharv.ngosmpwebappspringboot.service.CommentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequiredArgsConstructor
public class HomeController {
    private final PostService posts;
    private final TimelineDAO timeline;
    private final CommentService comments;
    private final MediaService media;
    private final PollService polls;

    @GetMapping("/")
    @Transactional(readOnly = true)
    public String home(Model model, @AuthenticationPrincipal CustomUserDetails user) {
        var latest = posts.feed(1, "", "", "newest").items().stream().limit(6).toList();
        model.addAttribute("latest", latest);
        model.addAttribute("likedPosts", comments.likedPosts(latest, user == null ? null : user.getUserId()));
        model.addAttribute("covers", media.forPosts(latest.stream().map(PostView::id).toList()));
        model.addAttribute("discussions", posts.feed(1, "discussion", "", "newest").items().stream().limit(3).toList());
        if (user == null || user.hasPermission(Permission.VOTE_VIEW)) {
            Integer viewer = user == null ? null : user.getUserId();
            polls.list("active", 1, viewer).items().stream().findFirst().ifPresent(poll -> {
                model.addAttribute("poll", poll);
                model.addAttribute("ballot", polls.ballot(poll.id(), viewer));
            });
        }
        return "home";
    }

    @GetMapping("/timeline")
    @Transactional(readOnly=true)
    public String timeline(Model model,@AuthenticationPrincipal CustomUserDetails user) {
        var worlds = timeline.history(user==null || user.hasPermission(Permission.VOTE_VIEW));
        model.addAttribute("worlds",worlds);
        var banners = new java.util.HashMap<Long,Long>();
        media.forPosts(worlds.stream().map(TimelineDAO.World::id).toList()).forEach((id,files)->
                files.stream().filter(file->file.mime().startsWith("image/")).findFirst().ifPresent(file->banners.put(id,file.id())));
        model.addAttribute("banners",banners);
        return "timeline";
    }

    @GetMapping("/feed")
    public String feed(@RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "") String q,
                       @RequestParam(defaultValue = "") String type,
                       @RequestParam(required=false) Long world,
                       @RequestParam(defaultValue = "newest") String sort, Model model,
                       @AuthenticationPrincipal CustomUserDetails user) {
        PostService.Page results = posts.feed(page, type, q.strip(), sort,world);
        model.addAttribute("world",world);
        model.addAttribute("worlds",timeline.choices());
        model.addAttribute("canCreateType",user!=null && posts.writableTypes(user).contains(type));
        model.addAttribute("posts", results);
        model.addAttribute("likedPosts", comments.likedPosts(results.items(), user == null ? null : user.getUserId()));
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
