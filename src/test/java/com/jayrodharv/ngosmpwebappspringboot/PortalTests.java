package com.jayrodharv.ngosmpwebappspringboot;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@PortalTest
@Transactional
class PortalTests {
    @Autowired JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(com.jayrodharv.ngosmpwebappspringboot.logging.RequestIdFilter.class))
            .apply(springSecurity()).build();
    }

    private MockHttpSession member() throws Exception {
        String name = UUID.randomUUID().toString();
        String email = name + "@example.org";
        mvc.perform(post("/auth/register").with(csrf()).param("displayName", name)
                .param("email", email).param("password", name).param("confirmPassword", name))
            .andExpect(redirectedUrl("/auth/login"));
        return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf())
                .param("username", email).param("password", name))
            .andExpect(redirectedUrl("/"))
            .andReturn().getRequest().getSession(false);
    }

    @Test
    void freshInstallSupportsRegistrationAndLogin() throws Exception {
        mvc.perform(get("/auth/register")).andExpect(status().isOk());
        mvc.perform(get("/auth/login")).andExpect(status().isOk());
        mvc.perform(get("/").session(member())).andExpect(status().isOk());
    }

    @Test
    void duplicateRegistrationDoesNotLeakDatabaseMessages() throws Exception {
        member();
        String email = jdbc.queryForObject("SELECT email FROM user ORDER BY user_id DESC LIMIT 1", String.class);
        mvc.perform(post("/auth/register").with(csrf()).param("displayName", "Another")
                .param("email", email).param("password", "long enough").param("confirmPassword", "long enough"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("already in use")))
            .andExpect(content().string(not(containsString("CALL sp_"))));
    }

    @Test
    void missingPagesAreTraceableAndApisReturnJson() throws Exception {
        MockHttpSession session = member();
        mvc.perform(get("/missing").session(session)).andExpect(status().isNotFound())
            .andExpect(header().exists("X-Request-ID"))
            .andExpect(content().string(containsString("Reference:")));
        mvc.perform(get("/api/missing").session(session)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.requestId").isNotEmpty()).andExpect(jsonPath("$.status").value(404));
    }

    private long draft(MockHttpSession owner, String title) throws Exception {
        var result = mvc.perform(post("/posts").session(owner).with(csrf())
                .param("title", title).param("body", "").param("type", "history"))
            .andExpect(status().is3xxRedirection()).andReturn();
        return Long.parseLong(result.getResponse().getRedirectedUrl().split("/")[2]);
    }

    @Test
    void draftIsPrivateAndPublishMakesItPublic() throws Exception {
        MockHttpSession owner = member();
        MockHttpSession other = member();
        String title = "Founding of " + UUID.randomUUID();
        mvc.perform(get("/posts/new").session(owner)).andExpect(status().isOk());
        long id = draft(owner, title);
        String url = "/posts/" + id;
        mvc.perform(get("/posts/drafts").session(owner)).andExpect(content().string(containsString(title)));
        mvc.perform(get("/posts/drafts").session(other)).andExpect(content().string(not(containsString(title))));
        mvc.perform(get("/")).andExpect(content().string(not(containsString(title))));
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(get(url + "/edit").session(other)).andExpect(status().isNotFound());
        mvc.perform(post(url + "/publish").session(other).with(csrf()).param("revision", "0")
                .param("title", title).param("body", "not mine")).andExpect(status().isNotFound());
        mvc.perform(post(url + "/publish").session(owner).with(csrf()).param("revision", "0")
                .param("title", title).param("body", "  ")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Add a story")));
        mvc.perform(post(url + "/edit").session(owner).with(csrf()).param("revision", "0")
                .param("title", title).param("body", "First block")).andExpect(redirectedUrl(url + "/edit"));
        mvc.perform(get(url + "/edit").session(owner)).andExpect(content().string(containsString("First block")));
        mvc.perform(post(url + "/edit").session(owner).with(csrf()).param("revision", "0")
                .param("title", title).param("body", "Stale tab")).andExpect(status().isConflict());
        mvc.perform(post(url + "/publish").session(owner).with(csrf()).param("revision", "1")
                .param("title", title).param("body", "<script>story</script>"))
            .andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(status().isOk())
            .andExpect(content().string(containsString("&lt;script&gt;story&lt;/script&gt;")));
        mvc.perform(get("/")).andExpect(content().string(containsString(title)));
        mvc.perform(get(url + "/edit").session(owner)).andExpect(status().isNotFound());
        draft(owner, title); // titles are not identifiers
    }

    @Test
    void draftControlsRequireLoginCsrfAndAnAllowedType() throws Exception {
        mvc.perform(get("/posts/new")).andExpect(redirectedUrl("/auth/login"));
        mvc.perform(get("/posts/drafts")).andExpect(redirectedUrl("/auth/login"));
        MockHttpSession session = member();
        mvc.perform(post("/posts").session(session).param("type", "history"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/posts").session(session).with(csrf()).param("type", "news"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/posts").session(session).with(csrf()).param("type", "guide")
                .param("title", "x".repeat(256))).andExpect(model().attributeHasFieldErrors("form", "title"));
        long id = draft(session, "");
        mvc.perform(get("/posts/" + id + "/edit").session(session))
            .andExpect(content().string(containsString("formaction=\"/posts/" + id + "/publish\"")))
            .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void directDenialOverridesInheritedPermissionAtLogin() throws Exception {
        member();
        var user = jdbc.queryForMap("SELECT user_id, email, display_name FROM user ORDER BY user_id DESC LIMIT 1");
        jdbc.update("""
                INSERT INTO user_permission(user_id, permission_id, effect, created_by)
                SELECT ?, permission_id, 'DENY', 1 FROM permission WHERE name = 'POST_CREATE'
                """, user.get("user_id"));
        var session = (MockHttpSession) mvc.perform(post("/auth/login").with(csrf())
                .param("username", user.get("email").toString()).param("password", user.get("display_name").toString()))
            .andExpect(redirectedUrl("/")).andReturn().getRequest().getSession(false);
        mvc.perform(post("/posts").session(session).with(csrf()).param("type", "history"))
            .andExpect(status().isForbidden());
    }

    @Test
    void publicFeedHasStablePagesAndNeverListsDrafts() throws Exception {
        var session = member();
        for (int i = 0; i < 21; i++) draft(session, "entry-" + i);
        mvc.perform(get("/posts/drafts").session(session))
            .andExpect(content().string(containsString("?page=2")))
            .andExpect(content().string(not(containsString("entry-0"))));
        mvc.perform(get("/posts/drafts?page=2").session(session))
            .andExpect(content().string(containsString("entry-0")));
        mvc.perform(get("/")).andExpect(content().string(not(containsString("entry-20"))));
    }

    @Test
    void anonymousApiCallsGetProblemsNotLoginForms() throws Exception {
        mvc.perform(get("/api/missing")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void rejectedRegistrationAndLoginDoNotDiscloseDetails() throws Exception {
        mvc.perform(post("/auth/register").with(csrf()).param("email", "bad")
                .param("displayName", "example").param("password", "short").param("confirmPassword", "short"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("valid email")));
        mvc.perform(post("/auth/login").with(csrf()).param("username", "system@localhost")
                .param("password", "not valid")).andExpect(redirectedUrl("/auth/login?error=true"));
    }

    @Test
    void staleEditorKeepsUnsavedWorkAvailableForCopying() throws Exception {
        MockHttpSession owner = member();
        String url = "/posts/" + draft(owner, "work") + "/edit";
        mvc.perform(post(url).session(owner).with(csrf()).param("revision", "0")
                .param("body", "Saved copy")).andExpect(redirectedUrl(url));
        mvc.perform(post(url).session(owner).with(csrf()).param("revision", "0")
                .param("body", "Unsaved notes")).andExpect(status().isConflict())
            .andExpect(content().string(containsString("Unsaved notes")));
        mvc.perform(get(url).session(owner)).andExpect(content().string(containsString("Saved copy")));
    }

    @Test
    void mediaFollowsPostVisibilityAndSupportsSeeking() throws Exception {
        var author = member();
        var visitor = member();
        long id = draft(author, "Travel log");
        String url = "/posts/" + id;
        var file = new org.springframework.mock.web.MockMultipartFile("file", "castle.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/castle.webp"));
        mvc.perform(multipart(url + "/media").file(file).session(visitor).with(csrf()))
            .andExpect(status().is4xxClientError());
        mvc.perform(multipart(url + "/media").file(file).session(author).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].mime").value("image/webp"));
        long fileId = jdbc.queryForObject("SELECT file_id FROM post_file WHERE post_id=?", Long.class, id);
        String src = "/media/" + id + "/" + fileId;
        mvc.perform(get(src)).andExpect(status().isNotFound());
        mvc.perform(get(src).session(visitor)).andExpect(status().isNotFound());
        mvc.perform(get(src).session(author).header("Range", "bytes=0-15"))
            .andExpect(status().isPartialContent()).andExpect(header().string("Content-Range", startsWith("bytes 0-15/")));
        mvc.perform(multipart(url + "/media").file(file).session(author).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(url + "/publish").session(author).with(csrf()).param("revision", "0")
                .param("title", "Travel log").param("body", "First stop")).andExpect(redirectedUrl(url));
        mvc.perform(get(src)).andExpect(status().isOk()).andExpect(content().bytes(file.getBytes()));
        mvc.perform(post(url + "/media/" + fileId + "/remove").session(author).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(src)).andExpect(status().isNotFound());
    }

    @Test
    void signingOutConfirmsLogoutAndEndsAccess() throws Exception {
        var session = member();
        mvc.perform(post("/auth/logout").session(session).with(csrf()))
            .andExpect(redirectedUrl("/auth/login?logout=true"));
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
        mvc.perform(get("/auth/login?logout=true"))
            .andExpect(content().string(containsString("You have been logged out.")));
    }

    @Test
    void communityPagesAndBuildDetailsUseRealPostData() throws Exception {
        var session = member();
        mvc.perform(get("/")).andExpect(content().string(containsString("SMP Community")));
        String title = "Castle " + UUID.randomUUID();
        String edit = mvc.perform(post("/posts").with(csrf()).session(session)
                .param("type", "build").param("title", title))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(edit).session(session)).andExpect(content().string(containsString("Choose Files")));
        String detail = edit.replace("/edit", "");
        mvc.perform(post(detail + "/publish").with(csrf()).session(session).param("revision", "0")
                .param("title", title).param("body", "Harbor").param("x", "-243").param("tags", "spawn, stone"))
            .andExpect(redirectedUrl(detail));
        mvc.perform(get(detail)).andExpect(content().string(containsString("-243")))
            .andExpect(content().string(containsString("stone")));
        mvc.perform(get("/feed?type=build&q=stone")).andExpect(content().string(containsString(title)));
        mvc.perform(get("/feed?type=discussion")).andExpect(content().string(not(containsString(title))));
    }
}
