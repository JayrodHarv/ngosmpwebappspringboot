package com.jayrodharv.ngosmpwebappspringboot;

import com.jayrodharv.ngosmpwebappspringboot.service.PostService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

@PortalTest
class DiscordWebhookTests {
    private static final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
    private static HttpServer server;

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
    void sendsOnlyCommittedLinks(@Autowired ApplicationEventPublisher events,
                                @Autowired TransactionTemplate transactions) throws Exception {
        transactions.executeWithoutResult(status -> {
            events.publishEvent(new PostService.Published(41));
            status.setRollbackOnly();
        });
        transactions.executeWithoutResult(status -> events.publishEvent(new PostService.Published(42)));
        assertEquals("{\"content\":\"New post on the portal: https://portal.example.org/posts/42\"}",
                messages.poll(5, TimeUnit.SECONDS));
        assertTrue(messages.isEmpty());
    }
}
