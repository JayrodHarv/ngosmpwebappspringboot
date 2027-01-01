package com.jayrodharv.ngosmpwebappspringboot.service;

import com.jayrodharv.ngosmpwebappspringboot.dao.PostDAO;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostView;
import com.jayrodharv.ngosmpwebappspringboot.media.MediaService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

@Component
@Slf4j
public class DiscordWebhook {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json;
    private final PostDAO posts;
    private final MediaService media;
    private final String webhook;
    private final String base;

    public DiscordWebhook(ObjectMapper json, PostDAO posts, MediaService media,
                          @Value("${DISCORD_WEBHOOK_URL:}") String webhook,
                          @Value("${PORTAL_PUBLIC_URL:}") String base) {
        this.json = json;
        this.posts = posts;
        this.media = media;
        this.webhook = webhook.strip();
        this.base = base.strip().replaceAll("/+$", "");
    }

    @TransactionalEventListener
    public void announce(PostService.Published event) {
        if (webhook.isEmpty()) return;
        try {
            URI link = URI.create(base + "/posts/" + event.id());
            if (link.getHost() == null || !"https".equalsIgnoreCase(link.getScheme())) {
                log.warn("Discord notification skipped: set PORTAL_PUBLIC_URL to the public HTTPS address");
                return;
            }
            // Use the public view so a private or removed post cannot produce a preview.
            var post = posts.find(event.id(), null);
            if (post.isEmpty()) return;
            var payload = Map.of(
                    "content", "<" + link + ">", // Suppress Discord's second, automatic link preview.
                    "allowed_mentions", Map.of("parse", List.of()),
                    "embeds", List.of(embed(post.get(), link)));
            var request = HttpRequest.newBuilder(URI.create(webhook))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                    .build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, failure) -> {
                if (failure != null || response.statusCode() / 100 != 2) {
                    log.warn("Discord notification failed postId={} status={}", event.id(),
                            response == null ? "unavailable" : response.statusCode());
                }
            });
        } catch (RuntimeException failure) {
            // Exception messages may include the webhook token.
            log.warn("Cannot send Discord notification postId={}; check webhook configuration", event.id());
        }
    }

    private Map<String, Object> embed(PostView post, URI link) {
        String profile = base + "/players/" + post.ownerId();
        var author = new LinkedHashMap<String, String>();
        author.put("name", post.author());
        author.put("url", profile);
        if (post.avatarId() != null) author.put("icon_url", profile + "/avatar?v=" + post.avatarId());

        var card = new LinkedHashMap<String, Object>();
        card.put("author", author);
        card.put("title", post.title());
        card.put("url", link.toString());
        card.put("description", excerpt(post.body()));
        card.put("color", 0xC7A6FF);
        card.put("timestamp", post.publishedAt().toInstant(ZoneOffset.UTC).toString());
        card.put("footer", Map.of("text", "No Go Outside · " + StringUtils.capitalize(post.type()),
                "icon_url", base + "/images/NoGoOutsideWebsiteIcon.png"));

        // Discord image embeds require a still image. The library returns unblocked files, cover first.
        var files = media.forPosts(List.of(post.id())).getOrDefault(post.id(), List.of());
        files.stream().filter(file -> file.mime().startsWith("image/")).findFirst().ifPresent(file ->
                card.put("image", Map.of("url", base + "/media/" + post.id() + "/" + file.id())));
        return card;
    }

    private static String excerpt(String body) {
        String text = body.replaceAll("\\s+", " ").strip();
        if (text.codePointCount(0, text.length()) > 300) {
            text = text.substring(0, text.offsetByCodePoints(0, 299)).stripTrailing() + "…";
        }
        // Keep portal text literal, including Markdown links and formatting characters.
        return text.replaceAll("([\\\\`*_~|<>\\[\\]])", "\\\\$1");
    }
}
