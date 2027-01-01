package com.jayrodharv.ngosmpwebappspringboot;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

@PortalTest
class DiscordWebhookTests {
    private static final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
    private static HttpServer server;
    @Autowired PostService posts;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    private final CustomUserDetails author = new CustomUserDetails("system", "SYSTEM", "", List.of(), 1,
            Set.of(Permission.POST_CREATE, Permission.POST_EDIT_OWN), Set.of());

    @DynamicPropertySource
    static void webhook(DynamicPropertyRegistry properties) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            try (exchange) {
                messages.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.start();
        properties.add("DISCORD_WEBHOOK_URL", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/hook");
        properties.add("PORTAL_PUBLIC_URL", () -> "https://portal.example.org/");
    }

    @AfterAll
    static void shutdown() {
        if (server != null) server.stop(0);
    }

    @Test
    void sendsOnlyCommittedPreviews(@Autowired TransactionTemplate transactions) throws Exception {
        var form = new PostForm("Harbor plans", "Hello @everyone\n[map](example) " + "🌊".repeat(400),
                "", null, null, null, null);
        long id = posts.create(author, "discussion", form);
        try {
            transactions.executeWithoutResult(status -> {
                assertTrue(posts.save(author, id, 0, form, true, null));
                status.setRollbackOnly();
            });
            assertTrue(posts.save(author, id, 0, form, true, null));
            String link = "https://portal.example.org/posts/" + id;
            var message = json.readTree(messages.poll(5, TimeUnit.SECONDS));
            assertEquals("<" + link + ">", message.at("/content").asString());
            assertTrue(message.at("/allowed_mentions/parse").isArray());
            assertEquals(0, message.at("/allowed_mentions/parse").size());
            var card = message.at("/embeds/0");
            assertEquals("Harbor plans", card.get("title").asString());
            assertEquals(link, card.get("url").asString());
            assertEquals("SYSTEM", card.at("/author/name").asString());
            assertEquals("No Go Outside · Discussion", card.at("/footer/text").asString());
            assertTrue(card.get("timestamp").asString().endsWith("Z"));
            String description = card.get("description").asString();
            assertTrue(description.startsWith("Hello @everyone \\[map\\](example)"));
            assertTrue(description.endsWith("🌊…"));
            assertFalse(card.has("image"));
            assertTrue(messages.isEmpty());
        } finally {
            jdbc.update("DELETE FROM post WHERE post_id=?", id);
        }
    }

    @Test
    void usesFirstPublicImageWhenCoverIsBlocked() throws Exception {
        var form = new PostForm("Harbor gallery", "The east dock", "", null, null, null, null);
        long id = posts.create(author, "history", form);
        try {
            for (int i = 0; i < 2; i++) {
                long file = jdbc.queryForObject("""
                        INSERT INTO file(name,file_type,hash,path,extension,mime_type,size_bytes,created_by,blocked)
                        VALUES ('dock.png','IMAGE',UUID(),'dock.png','png','image/png',512,1,?) RETURNING file_id
                        """, Long.class, i == 0);
                jdbc.update("INSERT INTO post_file(post_id,file_id,role,created_by) VALUES(?,?,?,1)",
                        id, file, i == 0 ? "COVER" : "GALLERY");
            }
            long image = jdbc.queryForObject("SELECT file_id FROM post_file WHERE post_id=? AND role='GALLERY'", Long.class, id);
            assertTrue(posts.save(author, id, 0, form, true, null));
            var message = json.readTree(messages.poll(5, TimeUnit.SECONDS));
            assertEquals("https://portal.example.org/media/" + id + "/" + image,
                    message.at("/embeds/0/image/url").asString());
        } finally {
            var files = jdbc.queryForList("SELECT file_id FROM post_file WHERE post_id=?", Long.class, id);
            jdbc.update("DELETE FROM post WHERE post_id=?", id);
            for (long file : files) jdbc.update("DELETE FROM file WHERE file_id=?", file);
        }
    }
}
