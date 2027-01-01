package com.jayrodharv.ngosmpwebappspringboot.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

@Component
@Slf4j
public class DiscordWebhook {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json;
    private final String webhook;
    private final String base;

    public DiscordWebhook(ObjectMapper json, @Value("${DISCORD_WEBHOOK_URL:}") String webhook,
                          @Value("${PORTAL_PUBLIC_URL:}") String base) {
        this.json = json;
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
            var request = HttpRequest.newBuilder(URI.create(webhook))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                            Map.of("content", "New post on the portal: " + link))))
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
}
