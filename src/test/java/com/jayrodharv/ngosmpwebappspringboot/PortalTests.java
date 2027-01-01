package com.jayrodharv.ngosmpwebappspringboot;

import java.util.UUID;
import java.util.List;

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
    void staffManageSharedTagsWithoutExposingPrivateDrafts() throws Exception {
        var owner = member();
        var mod = staff("MODERATOR");
        var admin = staff("ADMIN");
        String first = "/posts/"+draft(owner,"First");
        String second = "/posts/"+draft(owner,"Second");
        for (String url : List.of(first,second)) {
            mvc.perform(post(url+"/publish").session(owner).with(csrf()).param("revision","0")
                    .param("title","Docks").param("body","New docks").param("tags","Harbor")
                    .param("tagColors","#004600")).andExpect(redirectedUrl(url));
        }
        String edit = "/posts/"+draft(owner,"Private")+"/edit";
        mvc.perform(post(edit).session(owner).with(csrf()).param("revision","0")
                .param("tags","Harbor,Secret").param("tagColors","#004600,#fab400")).andExpect(redirectedUrl(edit));
        long id = jdbc.queryForObject("SELECT tag_id FROM tag WHERE name='Harbor'",Long.class);
        String path = "/admin/tags/"+id;
        mvc.perform(get("/admin/tags").session(owner)).andExpect(status().isForbidden());
        mvc.perform(post(path).session(owner).with(csrf()).param("revision","0").param("name","Mine")
                .param("color","#004600")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/tags").session(mod)).andExpect(status().isOk())
                .andExpect(content().string(containsString("#Harbor")))
                .andExpect(content().string(not(containsString("Secret"))));
        mvc.perform(post(path).session(mod).with(csrf()).param("revision","0").param("name","Port: East")
                .param("description","Eastern docks").param("color","#aadcfa"))
                .andExpect(redirectedUrl("/admin/tags")).andExpect(flash().attributeExists("success"));
        for (String url : List.of(first,second)) {
            mvc.perform(get(url)).andExpect(content().string(stringContainsInOrder("--pill:#aadcfa","#Port: East")));
        }
        mvc.perform(get(edit).session(owner)).andExpect(content().string(containsString("Port: East,Secret")));
        mvc.perform(get("/admin/tags?q=East").session(admin))
                .andExpect(content().string(containsString("Eastern docks")))
                .andExpect(model().attribute("freeColors",containsString("#004600")));
        mvc.perform(post(path).session(admin).with(csrf()).param("revision","0").param("name","Stale")
                .param("color","#004600")).andExpect(flash().attributeExists("error"));
        mvc.perform(post(path).session(admin).with(csrf()).param("revision","1").param("name","Port")
                .param("color","#aadcfa")).andExpect(flash().attributeExists("success"));
        mvc.perform(post(path).session(admin).with(csrf()).param("revision","2").param("name","Port")
                .param("color","#a6bddc")).andExpect(flash().attributeExists("error"));
    }

    @Test
    void worldAndTagColorsUseOnePaletteAndSurviveEditing() throws Exception {
        var admin = staff("ADMIN");
        String edit = mvc.perform(post("/posts").with(csrf()).session(admin).param("type","world")
                .param("title","Color Test")).andReturn().getResponse().getRedirectedUrl();
        String url = edit.replace("/edit","");
        mvc.perform(get(edit).session(admin)).andExpect(content().string(containsString("id=\"choose-world-color\"")))
                .andExpect(content().string(containsString("id=\"palette\"")));
        mvc.perform(post(url+"/publish").with(csrf()).session(admin).param("revision","0")
                .param("title","Color Test").param("body","World").param("periods[0].start","2026-01-01")
                .param("color","#aadcfa").param("tags","Harvest,Sky").param("tagColors","#fab400,#004600"))
                .andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(content().string(stringContainsInOrder("--pill:#fab400;--pill-ink:#000",
                "#Harvest","--pill:#004600;--pill-ink:#fff","#Sky")));
        mvc.perform(get("/timeline")).andExpect(content().string(containsString("data-color=\"#aadcfa\"")));
        String available = (String) mvc.perform(get(url+"/update").session(admin))
                .andExpect(content().string(containsString("data-original=\"#aadcfa\"")))
                .andReturn().getModelAndView().getModel().get("freeColors");
        org.hamcrest.MatcherAssert.assertThat(available,not(anyOf(containsString("#aadcfa"),containsString("#fab400"),
                containsString("#004600"),containsString("#a6bddc"))));
        mvc.perform(post(url+"/update").with(csrf()).session(admin).param("revision","1")
                .param("title","Color Test").param("body","Edited").param("periods[0].start","2026-01-01")
                .param("color","#aadcfa").param("tags","Harvest").param("tagColors","#0082fa"))
                .andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(content().string(containsString("--pill:#fab400")));
        mvc.perform(get(url+"/update").session(admin)).andExpect(model().attribute("freeColors",containsString("#004600")));
    }

    @Test
    void worldMustChooseAColorBeforePublishing() throws Exception {
        var admin = staff("ADMIN");
        String edit = mvc.perform(post("/posts").with(csrf()).session(admin).param("type","world"))
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(post(edit.replace("/edit","/publish")).with(csrf()).session(admin).param("revision","0")
                .param("title","New World").param("body","Our island").param("periods[0].start","2026-01-01"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form","color"))
                .andExpect(content().string(containsString("Choose a timeline color")));
    }

    @Test
    void unavailableWorldColorReturnsToTheEditor() throws Exception {
        var admin = staff("ADMIN");
        String edit = mvc.perform(post("/posts").with(csrf()).session(admin).param("type","world"))
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(post(edit).with(csrf()).session(admin).param("revision","0").param("title","New World")
                .param("color","#A6BDDC")).andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form","color"))
                .andExpect(content().string(containsString("That color is unavailable")));
    }

    @Test
    void tagCannotClaimACloseOffPaletteColor() throws Exception {
        var user = member();
        long id = draft(user,"Journal");
        mvc.perform(post("/posts/"+id+"/edit").session(user).with(csrf()).param("revision","0")
                .param("title","Journal").param("tags","Near match").param("tagColors","#a6bddd"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form","tags"));
    }

    @Test
    void twoNewTagsCannotClaimTheSameSwatch() throws Exception {
        var user = member();
        long id = draft(user,"Journal");
        mvc.perform(post("/posts/"+id+"/edit").session(user).with(csrf()).param("revision","0")
                .param("title","Journal").param("tags","One,Two").param("tagColors","#004600,#004600"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("form","tags"));
    }

    @Test
    void tagPickerSharesPublishedTagsButKeepsDraftTagsPrivate() throws Exception {
        var author = member();
        var reader = member();
        String world = jdbc.queryForObject("SELECT post_id FROM post WHERE slug='ngo-history-grontburg'",String.class);
        String url = "/posts/" + draft(author,"Harbor");
        mvc.perform(post(url+"/publish").session(author).with(csrf()).param("revision","0")
                .param("title","Harbor").param("body","New docks").param("worldId",world)
                .param("tags","Ocean,Harbor: East,Ocean")).andExpect(redirectedUrl(url));
        for (String page : List.of(url, "/feed", "/")) {
            mvc.perform(get(page)).andExpect(content().string(stringContainsInOrder(
                    "class=\"world-tag\"", "--pill:#a6bddc;--pill-ink:#000", "class=\"world-label\"", "World",
                    "Grontburg","--pill:#","#Ocean","--pill:#","#Harbor: East")));
        }
        mvc.perform(get(url+"/update").session(author))
                .andExpect(content().string(containsString("value=\"Ocean,Harbor: East\"")))
                .andExpect(content().string(containsString("id=\"tag-options\"")));
        String edit = "/posts/" + draft(reader,"Test") + "/edit";
        mvc.perform(post(edit).session(reader).with(csrf()).param("revision","0")
                .param("title","Test").param("tags","Private label")).andExpect(redirectedUrl(edit));
        mvc.perform(get(edit).session(reader)).andExpect(content().string(stringContainsInOrder(
                "id=\"tag-options\"","Harbor: East","Ocean","Private label")));
        mvc.perform(get(url+"/update").session(author)).andExpect(content().string(not(containsString("Private label"))));
        mvc.perform(post(url+"/update").session(author).with(csrf()).param("revision","1")
                .param("title","Harbor").param("body","New docks").param("tags","ocean,Market"))
                .andExpect(redirectedUrl(url));
        mvc.perform(get("/feed")).andExpect(content().string(containsString("#Ocean")))
                .andExpect(content().string(containsString("#Market")))
                .andExpect(content().string(not(containsString("#Harbor: East"))));
    }

    @Test
    void worldDraftRequiresPermissionAndKeepsMultiplePeriods() throws Exception {
        var player = member();
        var admin = staff("ADMIN");
        mvc.perform(post("/posts").with(csrf()).session(player).param("type","world")).andExpect(status().isBadRequest());
        String edit = mvc.perform(post("/posts").with(csrf()).session(admin).param("type","world")
                .param("title","Return Island")).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String url = edit.replace("/edit","");
        mvc.perform(get(edit).session(admin)).andExpect(status().isOk()).andExpect(content().string(containsString("periods[0].start")));
        mvc.perform(get("/timeline")).andExpect(status().isOk()).andExpect(content().string(not(containsString("Return Island"))));
        mvc.perform(post(url+"/publish").with(csrf()).session(admin).param("revision","0")
                .param("title","Return Island").param("body","Island server")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the play periods")));
        mvc.perform(post(url+"/publish").with(csrf()).session(admin).param("revision","0")
                .param("title","Return Island").param("body","Island server").param("color","#aadcfa")
                .param("periods[0].start","2020-01-01").param("periods[0].end","2020-03-10")
                .param("periods[0].estimatedEnd","true").param("periods[1].start","2024-05-01").param("periods[1].end",""))
                .andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().string(containsString("May 1, 2024")));
        mvc.perform(get(url+"/update").session(admin)).andExpect(content().string(containsString("periods[1].start")));
        mvc.perform(get("/timeline").session(admin)).andExpect(content().string(containsString("Return Island")));
        mvc.perform(get("/feed?type=world")).andExpect(content().string(containsString("Return Island")));
    }

    @Test
    void historicalWorldAcceptsBannerAndPreviouslyUnassignedPosts() throws Exception {
        var admin = staff("ADMIN");
        var player = member();
        String world = jdbc.queryForObject("SELECT post_id FROM post WHERE slug='ngo-history-memorial'",String.class);
        String url = "/posts/"+world;
        mvc.perform(get(url+"/update").session(admin)).andExpect(content().string(containsString("periods[2].start")));
        mvc.perform(get(url+"/update").session(player)).andExpect(status().isForbidden());
        mvc.perform(post(url+"/update").session(admin).with(csrf()).param("revision","0")
                .param("title","No Go Outside Memorial World").param("body","Updated world description")
                .param("periods[0].start","2024-06-19").param("periods[0].end","2024-12-01")
                .param("periods[1].start","2025-01-01")).andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(content().string(containsString("Updated world description")));
        var image = new org.springframework.mock.web.MockMultipartFile("file","banner.webp","image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        mvc.perform(multipart(url+"/media").file(image).session(player).with(csrf())).andExpect(status().is4xxClientError());
        mvc.perform(multipart(url+"/media").file(image).session(admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(content().string(containsString("/media/"+world+"/")));
        for (String type : List.of("build","discussion")) {
            String edit = mvc.perform(post("/posts").session(player).with(csrf()).param("type",type))
                    .andReturn().getResponse().getRedirectedUrl();
            String postUrl = edit.replace("/edit","");
            mvc.perform(post(postUrl+"/publish").session(player).with(csrf()).param("revision","0")
                    .param("title","Sample "+type).param("body","Existing text")).andExpect(redirectedUrl(postUrl));
            mvc.perform(post(postUrl+"/update").session(player).with(csrf()).param("revision","1")
                    .param("title","Sample "+type).param("body","Existing text").param("worldId",world)
                    .param(type.equals("build")?"dateBuilt":"eventDate",type.equals("build")?"2025-03-03":"2024-07-01T17:30"))
                    .andExpect(redirectedUrl(postUrl));
            mvc.perform(get(postUrl)).andExpect(content().string(containsString("No Go Outside Memorial World")));
        }
        mvc.perform(get(url)).andExpect(content().string(stringContainsInOrder("Sample discussion","Sample build")));
        mvc.perform(get("/timeline")).andExpect(content().string(stringContainsInOrder("Sample discussion","Sample build")));
        mvc.perform(get("/feed?world="+world+"&type=build")).andExpect(content().string(containsString("Sample build")))
                .andExpect(content().string(not(containsString("Sample discussion"))));
        mvc.perform(post(url+"/delete").session(admin).with(csrf()).param("revision","1")).andExpect(redirectedUrl("/feed"));
        mvc.perform(get("/timeline")).andExpect(content().string(not(containsString("Sample build"))));
        mvc.perform(get("/feed?type=build")).andExpect(content().string(containsString("Sample build")))
                .andExpect(content().string(not(containsString("No Go Outside Memorial World"))));
    }

    @Test
    void timelineOrdersSameDayEventsByTime() throws Exception {
        var player = member();
        for (String time : List.of("19:30","08:15")) {
            String url = "/posts/"+draft(player,"Meetup");
            mvc.perform(post(url+"/publish").session(player).with(csrf()).param("revision","0")
                    .param("title","Meetup").param("body","Gather here").param("eventDate","2024-06-02T"+time))
                    .andExpect(redirectedUrl(url));
        }
        mvc.perform(get("/timeline")).andExpect(content().string(stringContainsInOrder(
                "Other events","08:15 UTC","19:30 UTC")));
    }

    @Test
    void eventTimeOverridesBuildDateAndCanBeCleared() throws Exception {
        var player = member();
        String world = jdbc.queryForObject("SELECT post_id FROM post WHERE slug='ngo-history-grontburg'",String.class);
        String url = mvc.perform(post("/posts").session(player).with(csrf()).param("type","build"))
                .andReturn().getResponse().getRedirectedUrl().replace("/edit","");
        mvc.perform(post(url+"/publish").session(player).with(csrf()).param("revision","0")
                .param("title","Dawn").param("body","Story").param("dateBuilt","2020-01-01")
                .param("eventDate","2024-02-29T14:45")).andExpect(redirectedUrl(url));
        mvc.perform(get("/timeline")).andExpect(content().string(stringContainsInOrder(
                "Other events","2024-02-29T14:45","14:45 UTC","Dawn")));
        mvc.perform(get(url+"/update").session(player)).andExpect(content().string(containsString("value=\"2024-02-29T14:45")));
        for (int i=1;i<=2;i++) {
            mvc.perform(post(url+"/update").session(player).with(csrf()).param("revision",""+i)
                    .param("title","Dawn").param("body","Story").param("dateBuilt","2020-01-01").param("worldId",world)
                    .param("eventDate",i==1?"2023-12-31T23:59":"")).andExpect(redirectedUrl(url));
            mvc.perform(get("/posts/"+world)).andExpect(content().string(stringContainsInOrder(
                    i==1?"2023-12-31T23:59":"2020-01-01T00:00","Dawn")));
        }
    }

    @Test
    void voteEventEditLeavesBallotLocked() throws Exception {
        var author = member();
        String url = voteDraft(author);
        mvc.perform(pollForm(url+"/publish",author)).andExpect(redirectedUrl(url));
        mvc.perform(get(url).session(author)).andExpect(content().string(containsString("Edit event time")));
        mvc.perform(post(url+"/vote-event").session(member()).with(csrf()).param("revision","1")
                .param("eventDate","2025-01-01T09:00")).andExpect(status().isForbidden());
        mvc.perform(post(url+"/vote-event").session(author).with(csrf()).param("revision","1")
                .param("eventDate","2025-01-01T09:00").param("title","Changed")).andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(content().string(containsString("09:00 UTC")))
                .andExpect(content().string(containsString("Next project")));
        var admin = staff("ADMIN");
        mvc.perform(get(url+"/update").session(admin)).andExpect(status().isForbidden());
        mvc.perform(post(url+"/vote-event").session(admin).with(csrf()).param("revision","2")
                .param("eventDate","2025-01-01T11:00")).andExpect(redirectedUrl(url));
        mvc.perform(get(url)).andExpect(content().string(containsString("11:00 UTC")));
    }

    @Test
    void onlyPublishedWorldsCanBeAssigned() throws Exception {
        var player = member();
        var admin = staff("ADMIN");
        String worldDraft = mvc.perform(post("/posts").with(csrf()).session(admin)
                .param("type","world").param("title","Private world")).andReturn().getResponse().getRedirectedUrl();
        String id = worldDraft.split("/")[2];
        mvc.perform(get("/posts/new").session(player)).andExpect(content().string(not(containsString("Private world"))));
        String world = jdbc.queryForObject("SELECT post_id FROM post WHERE slug='ngo-history-grontburg'",String.class);
        mvc.perform(get("/posts/new?worldId="+world).session(player))
                .andExpect(content().string(containsString("name=\"worldId\" value=\""+world+"\"")));
        String edit = mvc.perform(post("/posts").with(csrf()).session(player).param("type","discussion")
                .param("worldId",world).param("title","test")).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(edit).session(player)).andExpect(content().string(containsString("selected=\"selected\">Grontburg")));
        mvc.perform(post(edit).with(csrf()).session(player).param("revision","0").param("worldId",id))
                .andExpect(status().isBadRequest());
    }

    @Test
    void freshInstallSupportsRegistrationAndLogin() throws Exception {
        mvc.perform(get("/auth/register")).andExpect(status().isOk()).andExpect(content().string(containsString(">Sign up</button>")));
        mvc.perform(get("/auth/login")).andExpect(status().isOk()).andExpect(content().string(containsString(">Sign in</button>")));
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
        var file = new org.springframework.mock.web.MockMultipartFile("file", "world.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        mvc.perform(multipart(url + "/media").file(file).session(visitor).with(csrf()))
            .andExpect(status().is4xxClientError());
        mvc.perform(multipart(url + "/media").file(file).session(author).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].mime").value("image/webp"));
        long fileId = jdbc.queryForObject("SELECT file_id FROM post_file WHERE post_id=?", Long.class, id);
        String src = "/media/" + id + "/" + fileId;
        var admin = staff("ADMIN");
        var mod = staff("MODERATOR");
        String preview = "/admin/uploads/" + fileId;
        mvc.perform(get("/admin/uploads").session(admin)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(preview)));
        mvc.perform(get(preview).session(mod)).andExpect(status().isForbidden());
        mvc.perform(post(preview).session(mod).with(csrf()).param("block","true")).andExpect(status().isForbidden());
        mvc.perform(post(preview).session(admin).param("block","true")).andExpect(status().isForbidden());
        mvc.perform(post(preview).session(admin).with(csrf()).param("block","true")).andExpect(redirectedUrl("/admin/uploads"));
        mvc.perform(get(src).session(author)).andExpect(status().isNotFound());
        mvc.perform(get(preview).session(admin)).andExpect(content().bytes(file.getBytes()));
        mvc.perform(get("/admin/uploads?blocked=true").session(admin)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Restore")));
        mvc.perform(post(preview).session(admin).with(csrf()).param("block","false")).andExpect(redirectedUrl("/admin/uploads"));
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
    void postSearchIncludesCreateButtonForMembersAndPreservesType() throws Exception {
        var player = member();
        for (String filter : List.of("", "?type=build", "?type=discussion", "?type=history")) {
            mvc.perform(get("/feed" + filter).session(player)).andExpect(content().string(stringContainsInOrder(
                    "class=\"row post-search\"", "href=\"/posts/new" + filter + "\"", "icons.svg#plus", "id=\"search\"", "id=\"sort\"")));
        }
        mvc.perform(get("/feed")).andExpect(content().string(containsString(">Sign in to post</a>")))
                .andExpect(content().string(not(containsString("aria-label=\"Create post\""))));
    }

    @Test
    void communityPagesAndBuildDetailsUseRealPostData() throws Exception {
        var session = member();
        mvc.perform(get("/")).andExpect(content().string(containsString("A Minecraft server")))
                .andExpect(content().string(containsString(">Sign up</a>")))
                .andExpect(content().string(not(containsString("Community"))));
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

    @Test
    void profilesProtectNamesAndReflectPublishedPosts() throws Exception {
        var owner = member();
        int id = jdbc.queryForObject("SELECT MAX(user_id) FROM user", Integer.class);
        String postUrl = "/posts/" + draft(owner, "Town square");
        mvc.perform(post(postUrl + "/publish").session(owner).with(csrf()).param("revision", "0")
                .param("title", "Town square").param("body", "First stop")).andExpect(redirectedUrl(postUrl));
        mvc.perform(multipart("/profile/edit").session(owner).with(csrf()).param("displayName", "Town Planner")
                .param("banner", "2")).andExpect(redirectedUrl("/players/" + id));
        mvc.perform(get(postUrl)).andExpect(content().string(containsString("Town Planner")))
                .andExpect(content().string(containsString("/players/" + id)));
        mvc.perform(get("/players/" + id)).andExpect(content().string(containsString("Town square")));
        var visitor = member();
        mvc.perform(multipart("/profile/edit").session(visitor).with(csrf()).param("displayName", "Town Planner")
                .param("banner", "2")).andExpect(content().string(containsString("already in use")));
        mvc.perform(multipart("/profile/edit").session(visitor).with(csrf()).param("displayName", "Other")
                .param("minecraftName", "bad name").param("banner", "13").param("bio", "a".repeat(501)))
            .andExpect(model().attributeHasFieldErrors("form", "minecraftName", "banner", "bio"));
    }

    @Test
    void quickPortraitChangesOnlyTheSignedInPlayer() throws Exception {
        var owner = member();
        String page = "/players/" + latestPlayer();
        var other = member();
        byte[] icon = getClass().getResourceAsStream("/static/images/NoGoOutsideWebsiteIcon.png").readAllBytes();
        mvc.perform(get(page).session(owner)).andExpect(content().string(containsString("Save picture")));
        mvc.perform(get(page).session(other)).andExpect(content().string(not(containsString("Save picture"))));
        mvc.perform(multipart("/profile/picture").file("picture", icon).session(owner))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/profile/picture").file("picture", icon).session(owner).with(csrf()))
                .andExpect(redirectedUrl(page));
        mvc.perform(get(page + "/avatar")).andExpect(status().isOk());
        mvc.perform(multipart("/profile/picture").file("picture", new byte[]{1}).session(owner).with(csrf()))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(get(page + "/avatar")).andExpect(status().isOk());
        mvc.perform(multipart("/profile/picture").param("removePicture","true").session(owner).with(csrf()))
                .andExpect(redirectedUrl(page));
        mvc.perform(get(page + "/avatar")).andExpect(status().isNotFound());
    }

    @Test
    void publicPanoramaSupportsStreaming() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(containsString("data-accent=\"purple\"")))
                .andExpect(content().string(containsString("panorama.js")));
        for (String name : java.util.List.of("ngo", "grontburg", "summerset")) {
            mvc.perform(get("/images/world/" + name + ".mp4").header("Range", "bytes=0-15"))
                    .andExpect(status().isPartialContent()).andExpect(content().contentType("video/mp4"))
                    .andExpect(header().string("Content-Range", startsWith("bytes 0-15/")));
        }
    }

    @Test
    void profileIsPublicButOnlyTheOwnerCanChangeIt() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(containsString("data-theme=\"dark\"")));
        mvc.perform(get("/profile/edit")).andExpect(status().is3xxRedirection());
        var owner = member();
        int id = jdbc.queryForObject("SELECT MAX(user_id) FROM user", Integer.class);
        String page = "/players/" + id;
        draft(owner, "Private blueprints");
        mvc.perform(get("/profile/edit").session(owner)).andExpect(status().isOk());
        byte[] icon = getClass().getResourceAsStream("/static/images/NoGoOutsideWebsiteIcon.png").readAllBytes();
        mvc.perform(multipart("/profile/edit").file("picture", icon).session(owner).with(csrf())
                .param("displayName", "Sky Builder").param("minecraftName", "Stone_1").param("banner", "4")
                .param("bio", "<script>mine()</script>"))
            .andExpect(model().hasNoErrors()).andExpect(redirectedUrl(page));
        mvc.perform(get(page)).andExpect(status().isOk()).andExpect(content().string(containsString("Stone_1")))
            .andExpect(content().string(containsString("&lt;script&gt;mine()")))
            .andExpect(content().string(not(containsString("Private blueprints"))))
            .andExpect(content().string(not(containsString("@example.org"))));
        mvc.perform(get(page + "/avatar")).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        mvc.perform(get("/").session(owner)).andExpect(content().string(containsString("Sky Builder")));
        mvc.perform(multipart("/profile/edit").session(member()).with(csrf()).param("userId", "" + id)
                .param("displayName", "Someone Else").param("banner", "2").param("removePicture", "true"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get(page)).andExpect(content().string(containsString("Sky Builder")));
        mvc.perform(multipart("/profile/edit").file("picture", new byte[]{1,2}).with(csrf()).session(owner)
                .param("displayName", "Changed").param("banner", "1"))
            .andExpect(content().string(containsString("PNG or JPEG")));
        mvc.perform(get(page + "/avatar")).andExpect(status().isOk());
        mvc.perform(multipart("/profile/edit").session(owner).with(csrf()).param("removePicture", "true")
                .param("displayName", "Sky Builder").param("banner", "1")).andExpect(redirectedUrl(page));
        mvc.perform(get(page + "/avatar")).andExpect(status().isNotFound());
    }

    private String publish(MockHttpSession author, String type) throws Exception {
        String edit = mvc.perform(post("/posts").session(author).with(csrf()).param("type", type)
                .param("title", "Harbor plans")).andReturn().getResponse().getRedirectedUrl();
        String url = edit.replace("/edit", "");
        mvc.perform(post(url + "/publish").session(author).with(csrf()).param("revision", "0")
                .param("title", "Harbor plans").param("body", "Where should we build?"))
            .andExpect(redirectedUrl(url));
        return url;
    }

    @Test
    void likesAreUniqueScopedAndRankTheFeed() throws Exception {
        var owner = member();
        var reader = member();
        String first = publish(owner, "history");
        String other = publish(owner, "discussion");
        mvc.perform(post(first + "/comments").session(reader).with(csrf()).param("body", "I like this"))
                .andExpect(status().is3xxRedirection());
        long id = jdbc.queryForObject("SELECT MAX(message_id) FROM message", Long.class);
        String comment = "/comments/" + id + "/like";
        for (String target : List.of(first + "/like", first + comment)) {
            mvc.perform(post(target).session(reader).param("liked", "true")).andExpect(status().isForbidden());
            for (var actor : List.of(reader, reader, owner)) {
                mvc.perform(post(target).session(actor).with(csrf()).param("liked", "true"))
                        .andExpect(status().is3xxRedirection());
            }
        }
        mvc.perform(get(first).session(reader)).andExpect(content().string(stringContainsInOrder(
                "Unlike", "2 likes", "I like this", "Unlike", "2 likes")));
        mvc.perform(get("/feed").session(reader)).andExpect(content().string(stringContainsInOrder(
                first + "/like", "aria-label=\"Unlike\"", "icons.svg#thumbs-up", "2 likes")));
        mvc.perform(post(first + "/like").session(reader).with(csrf()).param("inline", "true").param("liked", "true"))
                .andExpect(status().isOk()).andExpect(content().string("2"));
        mvc.perform(get("/feed?sort=likes&q=Harbor")).andExpect(content().string(stringContainsInOrder(
                first + "#comments", other + "#comments")));
        mvc.perform(post(other + comment).session(reader).with(csrf()).param("liked", "true"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/posts/" + draft(owner, "Unpublished") + "/like").session(owner).with(csrf())
                .param("liked", "true")).andExpect(status().isNotFound());
        for (String target : List.of(first + "/like", first + comment)) {
            mvc.perform(post(target).session(reader).with(csrf()).param("liked", "false"))
                    .andExpect(status().is3xxRedirection());
        }
        mvc.perform(get(first).session(reader)).andExpect(content().string(not(containsString("Unlike"))))
                .andExpect(content().string(stringContainsInOrder("1 like", "I like this", "1 like")));
    }

    @Test
    void postAndCommentTimesIncludeUtcOffsetsAndTwelveHourFallbacks() throws Exception {
        var author = member();
        String url = publish(author, "discussion");
        mvc.perform(post(url + "/comments").session(author).with(csrf()).param("body", "Hello"));
        long id = Long.parseLong(url.substring(7));
        jdbc.update("UPDATE post SET published_at='2026-06-10 17:35:10' WHERE post_id=?", id);
        jdbc.update("UPDATE message JOIN post_comment USING(message_id) SET created_at='2026-06-11 00:05:10' WHERE post_id=?", id);
        mvc.perform(get(url).session(author)).andExpect(content().string(stringContainsInOrder(
                "datetime=\"2026-06-10T17:35:10Z\"", "5:35 PM UTC", "icons.svg#thumbs-up",
                "icons.svg#pencil", "icons.svg#trash-2", "datetime=\"2026-06-11T00:05:10Z\"", "12:05 AM UTC")));
    }

    @Test
    void commentMediaIsValidatedAndFollowsCommentVisibility() throws Exception {
        var owner = member();
        var reader = member();
        String url = publish(owner, "discussion");
        mvc.perform(get(url).session(reader)).andExpect(content().string(containsString("name=\"files\"")));
        var image = new org.springframework.mock.web.MockMultipartFile("files", "world.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        var video = new org.springframework.mock.web.MockMultipartFile("files", "world.mp4", "video/mp4",
                getClass().getResourceAsStream("/static/images/world/grontburg.mp4"));
        mvc.perform(multipart(url + "/comments").file(image).file("files", "invalid".getBytes())
                .session(reader).with(csrf()).param("body", "Invalid batch")).andExpect(flash().attributeExists("commentError"));
        mvc.perform(multipart(url + "/comments").file(image).file(video).session(reader).with(csrf())
                .param("body", "See the harbor")).andExpect(status().is3xxRedirection());
        long id = jdbc.queryForObject("SELECT MAX(message_id) FROM message", Long.class);
        var files = jdbc.queryForList("SELECT file_id FROM message_file WHERE message_id=? ORDER BY sort_order", Long.class, id);
        String src = "/media/" + url.substring(7) + "/comments/" + id + "/";
        mvc.perform(get(url)).andExpect(content().string(not(containsString("Invalid batch"))))
                .andExpect(content().string(stringContainsInOrder("See the harbor", src + files.get(0), src + files.get(1))));
        mvc.perform(get(src + files.get(1)).header("Range", "bytes=0-15")).andExpect(status().isPartialContent());
        mvc.perform(get(src + files.get(0))).andExpect(content().contentType("image/webp"));
        jdbc.update("UPDATE file SET blocked=1 WHERE file_id=?", files.get(0));
        mvc.perform(get(src + files.get(0))).andExpect(status().isNotFound());
        mvc.perform(post(url + "/comments/" + id + "/delete").session(reader).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(src + files.get(1))).andExpect(status().isNotFound());
    }

    @Test
    void commentsAndRepliesWorkOnPostsAndDiscussions() throws Exception {
        var author = member();
        var reader = member();
        for (String type : java.util.List.of("history", "discussion")) {
            String url = publish(author, type);
            String comments = url + "/comments";
            mvc.perform(post(comments).session(reader).with(csrf()).param("body", "<b>East dock</b>"))
                .andExpect(status().is3xxRedirection());
            long id = jdbc.queryForObject("SELECT MAX(message_id) FROM message", Long.class);
            String item = comments + "/" + id;
            mvc.perform(get(url)).andExpect(content().string(containsString("&lt;b&gt;East dock&lt;/b&gt;")))
                .andExpect(content().string(containsString("Sign in to comment")));
            mvc.perform(post(item + "/edit").session(author).with(csrf()).param("body", "Hijack"))
                .andExpect(status().isNotFound());
            mvc.perform(post(item + "/delete").session(author).with(csrf())).andExpect(status().isNotFound());
            mvc.perform(post(item + "/edit").session(reader).with(csrf()).param("body", "North pier"))
                .andExpect(status().is3xxRedirection());
            mvc.perform(post(comments).session(author).with(csrf()).param("body", "Agreed!").param("parentId", "" + id))
                .andExpect(status().is3xxRedirection());
            mvc.perform(get(url).session(reader)).andExpect(content().string(containsString("North pier")))
                .andExpect(content().string(containsString("Replying to")));
            mvc.perform(get("/feed")).andExpect(content().string(containsString(url + "#comments")));
            mvc.perform(post(item + "/delete").session(reader).with(csrf())).andExpect(status().is3xxRedirection());
            mvc.perform(get(url)).andExpect(content().string(not(containsString("North pier"))))
                .andExpect(content().string(containsString("Agreed!")));
        }
    }

    @Test
    void commentsRequirePublishedPostValidTextAndSamePostParent() throws Exception {
        var owner = member();
        String url = publish(owner, "discussion") + "/comments";
        mvc.perform(post(url).with(csrf()).param("body", "guest")).andExpect(redirectedUrl("/auth/login"));
        mvc.perform(post(url).session(owner).param("body", "csrf")).andExpect(status().isForbidden());
        mvc.perform(post("/posts/" + draft(owner, "Draft") + "/comments").session(owner).with(csrf())
                .param("body", "hidden")).andExpect(status().isNotFound());
        for (String bad : java.util.List.of("  ", "a".repeat(2001))) {
            mvc.perform(post(url).session(owner).with(csrf()).param("body", bad)).andExpect(flash().attributeExists("commentError"));
        }
        mvc.perform(post(url).session(owner).with(csrf()).param("body", "Valid")).andExpect(status().is3xxRedirection());
        long id = jdbc.queryForObject("SELECT MAX(message_id) FROM message", Long.class);
        String other = publish(owner, "history") + "/comments";
        mvc.perform(post(other).session(owner).with(csrf()).param("body", "cross post").param("parentId", "" + id))
            .andExpect(status().isNotFound());
        mvc.perform(post(other + "/" + id + "/delete").session(owner).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void commentPagesNeverExposePrivateMessages() throws Exception {
        var owner = member();
        String url = publish(owner, "discussion");
        long postId = Long.parseLong(url.substring("/posts/".length()));
        long direct = jdbc.queryForObject("""
                INSERT INTO message(message_type, body, created_by)
                SELECT 'DIRECT', 'Private text', created_by FROM post WHERE post_id=? RETURNING message_id
                """, Long.class, postId);
        // Even an incorrectly linked private message must not appear or accept replies.
        jdbc.update("INSERT INTO post_comment(message_id,post_id) VALUES (?,?)", direct, postId);
        mvc.perform(post(url + "/comments").session(owner).with(csrf()).param("body", "Reply")
                .param("parentId", "" + direct)).andExpect(status().isNotFound());
        for (int i = 1; i <= 21; i++) {
            mvc.perform(post(url + "/comments").session(owner).with(csrf()).param("body", "Note [" + i + "]"))
                .andExpect(status().is3xxRedirection());
        }
        mvc.perform(get(url)).andExpect(content().string(containsString("Note [21]")))
            .andExpect(content().string(not(containsString("Note [1]"))))
            .andExpect(content().string(containsString("?commentPage=2#comments")));
        mvc.perform(get(url + "?commentPage=2")).andExpect(content().string(containsString("Note [1]")))
            .andExpect(content().string(not(containsString("Private text"))))
            .andExpect(content().string(containsString("21 comments")));
        long root = jdbc.queryForObject("SELECT message_id FROM message WHERE body='Note [1]'", Long.class);
        long parent = root;
        for (String text : List.of("First reply", "Nested reply", "Second reply")) {
            mvc.perform(post(url + "/comments").session(owner).with(csrf()).param("body", text)
                    .param("parentId", "" + parent).param("page", "2"))
                    .andExpect(redirectedUrlPattern(url + "?commentPage=2#comment-*"));
            parent = text.equals("Nested reply") ? root : jdbc.queryForObject("SELECT MAX(message_id) FROM message", Long.class);
        }
        mvc.perform(get(url)).andExpect(content().string(not(containsString("First reply"))));
        mvc.perform(get(url + "?commentPage=2")).andExpect(content().string(stringContainsInOrder(
                "Note [1]", "--depth:1", "First reply", "--depth:2", "Nested reply", "--depth:1", "Second reply")));
    }

    private int latestPlayer() {
        return jdbc.queryForObject("SELECT MAX(user_id) FROM user", Integer.class);
    }

    private MockHttpSession staff(String role) throws Exception {
        var session = member();
        jdbc.update("INSERT INTO user_role(user_id,role_id,created_by) SELECT ?,role_id,1 FROM role WHERE name=?",
                latestPlayer(), role);
        return session;
    }

    @Test
    void dashboardControlsRolesAndOverridesWithoutRelogin() throws Exception {
        var admin = staff("ADMIN");
        var player = member();
        String path = "/admin/users/" + latestPlayer();
        mvc.perform(get("/admin")).andExpect(redirectedUrl("/auth/login"));
        mvc.perform(get("/admin").session(player)).andExpect(status().isForbidden());
        mvc.perform(get("/admin").session(admin)).andExpect(status().isOk()).andExpect(content().string(containsString("Published posts")));
        mvc.perform(get("/admin/users").session(admin)).andExpect(status().isOk());
        mvc.perform(get(path).session(admin)).andExpect(status().isOk()).andExpect(content().string(containsString("POST_CREATE")));
        mvc.perform(get("/admin/roles").session(admin)).andExpect(status().isOk());
        mvc.perform(post("/admin/roles").session(admin).with(csrf()).param("name", "Builders").param("description", "Build team")
                .param("color", "#128065")).andExpect(status().is3xxRedirection());
        String id = jdbc.queryForObject("SELECT role_id FROM role WHERE name='Builders'", String.class);
        String role = "/admin/roles/" + id;
        mvc.perform(get(role).session(admin)).andExpect(status().isOk());
        mvc.perform(post(role + "/permissions").session(admin).with(csrf()).param("permission", "TAG_CREATE").param("action", "add"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post(path + "/roles").session(admin).with(csrf()).param("roleId", id).param("action", "add"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get(path).session(admin)).andExpect(content().string(containsString("Builders")));
        mvc.perform(post(path + "/permissions").session(admin).with(csrf()).param("permission", "POST_CREATE").param("effect", "DENY"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get("/posts/new").session(player)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/permissions").session(admin).with(csrf()).param("permission", "POST_CREATE").param("effect", "INHERIT"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get("/posts/new").session(player)).andExpect(status().isOk());
        mvc.perform(post(path + "/roles").session(admin).with(csrf()).param("roleId", id).param("action", "remove"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post(role + "/delete").session(admin).with(csrf())).andExpect(redirectedUrl("/admin/roles"));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM role WHERE role_id=?", Integer.class, id));
        mvc.perform(post(path + "/status").session(admin).with(csrf()).param("status", "LOCKED")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/posts/new").session(player)).andExpect(status().is3xxRedirection());
        mvc.perform(post(path + "/status").session(admin).with(csrf()).param("status", "ACTIVE")).andExpect(status().is3xxRedirection());
    }

    @Test
    void staffBoundariesProtectAdminAndSystemRoles() throws Exception {
        var admin = staff("ADMIN");
        String self = "/admin/users/" + latestPlayer();
        var mod = staff("MODERATOR");
        var player = member();
        String path = "/admin/users/" + latestPlayer();
        mvc.perform(get("/admin").session(mod)).andExpect(status().isOk());
        mvc.perform(get(path).session(mod)).andExpect(status().isOk());
        mvc.perform(post("/admin/roles").session(mod).with(csrf()).param("name", "Residents").param("description", "Local"))
            .andExpect(status().is3xxRedirection());
        String roleId = jdbc.queryForObject("SELECT role_id FROM role WHERE name='Residents'", String.class);
        mvc.perform(post("/admin/roles/" + roleId).session(mod).with(csrf()).param("name", "Locals").param("description", "Local"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post(path + "/roles").session(mod).with(csrf()).param("roleId", roleId).param("action", "add"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/roles/" + roleId + "/permissions").session(mod).with(csrf())
                .param("permission", "ADMIN_DASHBOARD").param("action", "add")).andExpect(status().isForbidden());
        mvc.perform(post(self + "/status").session(admin).with(csrf()).param("status", "LOCKED")).andExpect(status().isForbidden());
        mvc.perform(post(self + "/status").session(mod).with(csrf()).param("status", "LOCKED")).andExpect(status().isForbidden());
        mvc.perform(post(path + "/roles").session(mod).with(csrf()).param("roleId", "1").param("action", "add"))
            .andExpect(status().isForbidden());
        mvc.perform(post(path + "/roles").session(player).with(csrf()).param("roleId", "1").param("action", "add"))
            .andExpect(status().isForbidden());
        mvc.perform(post(path + "/permissions").session(mod).with(csrf()).param("permission", "ADMIN_DASHBOARD").param("effect", "GRANT"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/admin/roles/2/permissions").session(admin).with(csrf()).param("permission", "USER_LOCK").param("action", "add"))
            .andExpect(status().isForbidden());
        mvc.perform(post(path + "/status").session(admin).param("status", "LOCKED")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/users/1").session(admin)).andExpect(status().isNotFound());
    }

    @Test
    void customRolesAndExplicitOverridesReachRealFeatures() throws Exception {
        var admin = staff("ADMIN");
        var player = member();
        String path = "/admin/users/" + latestPlayer();
        mvc.perform(post("/admin/roles").session(admin).with(csrf()).param("name", "Reporter").param("description", "News"))
            .andExpect(status().is3xxRedirection());
        String role = jdbc.queryForObject("SELECT role_id FROM role WHERE name='Reporter'", String.class);
        mvc.perform(post("/admin/roles/" + role + "/permissions").session(admin).with(csrf())
                .param("permission", "POST_PUBLISH_NEWS").param("action", "add")).andExpect(status().is3xxRedirection());
        mvc.perform(post(path + "/roles").session(admin).with(csrf()).param("roleId", role).param("action", "add"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get("/posts/new").session(player)).andExpect(content().string(containsString("value=\"news\"")));
        String url = publish(player, "news");
        mvc.perform(post(path + "/permissions").session(admin).with(csrf()).param("permission", "COMMENT_CREATE").param("effect", "DENY"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post(url + "/comments").session(player).with(csrf()).param("body", "Blocked")).andExpect(status().isForbidden());
        mvc.perform(post(path + "/permissions").session(admin).with(csrf()).param("permission", "COMMENT_CREATE").param("effect", "GRANT"))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post(url + "/comments").session(player).with(csrf()).param("body", "Allowed")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/roles/" + role + "/permissions").session(admin).with(csrf())
                .param("permission", "POST_PUBLISH_NEWS").param("action", "remove")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/posts/new").session(player)).andExpect(content().string(not(containsString("value=\"news\""))));
        mvc.perform(get("/admin").session(admin)).andExpect(content().string(containsString("POST_PUBLISH_NEWS")));
    }

    @Test
    void publishedEditsKeepThePostPublicAndRejectStaleChanges() throws Exception {
        var owner = member();
        var other = member();
        String url = publish(owner, "build");
        long id = Long.parseLong(url.substring(7));
        var timestamp = jdbc.queryForObject("SELECT published_at FROM post WHERE post_id=?", java.sql.Timestamp.class, id);
        mvc.perform(post(url + "/comments").session(other).with(csrf()).param("body", "Keep this reply"))
                .andExpect(status().is3xxRedirection());
        var file = new org.springframework.mock.web.MockMultipartFile("file", "dock.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        mvc.perform(multipart(url + "/media").file(file).session(owner).with(csrf())).andExpect(status().isOk());
        String attachment = "/media/" + id + "/" + jdbc.queryForObject(
                "SELECT file_id FROM post_file WHERE post_id=?", Long.class, id);
        mvc.perform(get(url).session(owner)).andExpect(content().string(containsString("Edit post")))
                .andExpect(content().string(containsString("Delete post")));
        mvc.perform(get(url + "/update").session(owner)).andExpect(content().string(containsString("Harbor plans")));
        mvc.perform(get(url + "/update").session(other)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/update").session(other).with(csrf()).param("revision", "1")
                .param("title", "Not mine").param("body", "No")).andExpect(status().isForbidden());
        mvc.perform(post(url + "/update").session(owner).with(csrf()).param("revision", "1").param("title", " "))
                .andExpect(model().attributeHasFieldErrors("form", "title", "body"));
        mvc.perform(post(url + "/update").session(owner).with(csrf()).param("revision", "1")
                .param("title", "New pier").param("body", "Progress").param("tags", "ocean").param("x", "-428"))
                .andExpect(redirectedUrl(url));
        mvc.perform(post(url + "/update").session(owner).with(csrf()).param("revision", "1")
                .param("title", "Stale").param("body", "Old")).andExpect(status().isConflict());
        mvc.perform(post(url + "/delete").session(owner).with(csrf()).param("revision", "1")).andExpect(status().isConflict());
        mvc.perform(get(url)).andExpect(content().string(containsString("New pier")))
                .andExpect(content().string(containsString("Keep this reply"))).andExpect(content().string(containsString("ocean")))
                .andExpect(content().string(containsString("-428")));
        org.junit.jupiter.api.Assertions.assertEquals(timestamp,
                jdbc.queryForObject("SELECT published_at FROM post WHERE post_id=?", java.sql.Timestamp.class, id));
        mvc.perform(get(attachment)).andExpect(status().isOk());
        mvc.perform(post(url + "/delete").session(owner).with(csrf()).param("revision", "2")).andExpect(redirectedUrl("/feed"));
        mvc.perform(get(attachment).session(owner)).andExpect(status().isNotFound());
        mvc.perform(get(url + "/update").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(get("/feed")).andExpect(content().string(not(containsString("New pier"))));
    }

    @Test
    void moderatingBuildMediaRequiresBuildEditAccess() throws Exception {
        var owner = member();
        String url = publish(owner, "build");
        var mod = staff("MODERATOR");
        int editor = latestPlayer();
        var file = new org.springframework.mock.web.MockMultipartFile("file", "dock.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        mvc.perform(get(url + "/update").session(mod)).andExpect(status().isOk());
        mvc.perform(multipart(url + "/media").file(file).session(mod).with(csrf())).andExpect(status().isOk());
        long fileId = jdbc.queryForObject("SELECT file_id FROM post_file WHERE post_id=?", Long.class, url.substring(7));
        jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id,effect,created_by)
                SELECT ?,permission_id,'DENY',1 FROM permission WHERE name='BUILD_EDIT_ALL'
                """, editor);
        mvc.perform(get(url + "/update").session(mod)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/media/" + fileId + "/remove").session(mod).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/media/" + url.substring(7) + "/" + fileId)).andExpect(status().isOk());
    }

    @Test
    void staffEditPublishedPostsWithoutTakingOwnershipOrOpeningDrafts() throws Exception {
        var owner = member();
        int author = latestPlayer();
        String url = publish(owner, "discussion");
        String draftUrl = "/posts/" + draft(owner, "Private");
        var mod = staff("MODERATOR");
        int editor = latestPlayer();
        var admin = staff("ADMIN");
        int adminId = latestPlayer();
        jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id,effect,created_by)
                SELECT ?,permission_id,'DENY',1 FROM permission WHERE name IN ('POST_EDIT_ALL','ADMIN_DASHBOARD')
                """, adminId);
        var permissions = jdbc.queryForList("CALL sp_user_permission_list(?)", adminId).stream()
                .map(row -> row.get("name")).toList();
        for (var permission : com.jayrodharv.ngosmpwebappspringboot.model.Permission.values())
            org.junit.jupiter.api.Assertions.assertTrue(permissions.contains(permission.name()), permission.name());
        mvc.perform(get("/admin").session(admin)).andExpect(status().isOk());
        for (var actor : List.of(mod, admin)) {
            mvc.perform(get(url).session(actor)).andExpect(content().string(containsString("Edit post")));
            mvc.perform(get(url + "/update").session(actor)).andExpect(status().isOk());
            mvc.perform(get(draftUrl + "/edit").session(actor)).andExpect(status().isNotFound());
        }
        mvc.perform(post(url + "/update").session(mod).with(csrf()).param("revision", "1")
                .param("title", "Edited").param("body", "Corrected")).andExpect(redirectedUrl(url));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM post WHERE post_id=? AND created_by=? AND updated_by=? AND revision=2
                """, Integer.class, url.substring("/posts/".length()), author, editor));
        mvc.perform(post(url + "/update").session(admin).with(csrf()).param("revision", "1")
                .param("title", "Stale").param("body", "Old")).andExpect(status().isConflict());
        mvc.perform(post(url + "/update").session(admin).with(csrf()).param("revision", "2")
                .param("title", "Reviewed").param("body", "Final")).andExpect(redirectedUrl(url));
        mvc.perform(get(url + "/update").session(owner)).andExpect(content().string(containsString("Reviewed")));
        mvc.perform(post("/admin/users/" + editor + "/permissions").session(admin).with(csrf())
                .param("permission", "POST_EDIT_ALL").param("effect", "DENY")).andExpect(status().is3xxRedirection());
        mvc.perform(get(url + "/update").session(mod)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/update").session(mod).with(csrf()).param("revision", "3")
                .param("title", "Denied").param("body", "Denied")).andExpect(status().isForbidden());
    }

    @Test
    void removalRequiresOwnershipOrExplicitModerationAndNeverOpensAnotherDraft() throws Exception {
        var owner = member();
        var reader = member();
        int readerId = latestPlayer();
        var admin = staff("ADMIN");
        var moderator = staff("MODERATOR");
        String url = publish(owner, "discussion");
        mvc.perform(get(url).session(reader)).andExpect(content().string(not(containsString("Remove post"))));
        mvc.perform(post(url + "/delete").session(reader).with(csrf()).param("revision", "1")).andExpect(status().isForbidden());
        mvc.perform(post(url + "/delete").session(admin).param("revision", "1")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/users/" + readerId + "/permissions").session(admin).with(csrf())
                .param("permission", "POST_DELETE_ALL").param("effect", "GRANT")).andExpect(status().is3xxRedirection());
        for (var actor : java.util.List.of(reader, moderator, admin)) {
            mvc.perform(get(url).session(actor)).andExpect(content().string(containsString("Remove post")));
            if (actor == reader) mvc.perform(get(url + "/update").session(reader)).andExpect(status().isForbidden());
            mvc.perform(post(url + "/delete").session(actor).with(csrf()).param("revision", "1")).andExpect(redirectedUrl("/feed"));
            mvc.perform(get(url)).andExpect(status().isNotFound());
            mvc.perform(post(url + "/comments").session(owner).with(csrf()).param("body", "late")).andExpect(status().isNotFound());
            url = publish(owner, "discussion");
        }
        String draftUrl = "/posts/" + draft(owner, "Private");
        for (String action : java.util.List.of("/delete", "/discard")) {
            mvc.perform(post(draftUrl + action).session(admin).with(csrf()).param("revision", "0")).andExpect(status().isNotFound());
        }
        mvc.perform(post(draftUrl + "/discard").session(owner).with(csrf()).param("revision", "0"))
                .andExpect(redirectedUrl("/posts/drafts"));
        mvc.perform(get(draftUrl + "/edit").session(owner)).andExpect(status().isNotFound());
    }

    private String voteDraft(MockHttpSession owner) throws Exception {
        String edit = mvc.perform(post("/posts").session(owner).with(csrf()).param("type", "vote")
                .param("title", "Next project").param("body", "Choose a site"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(edit).session(owner)).andExpect(content().string(containsString("Vote options")));
        return edit.replace("/edit", "");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder pollForm(String url, MockHttpSession owner) {
        return post(url).session(owner).with(csrf()).param("revision", "0").param("title", "Next project")
                .param("body", "Choose a site").param("choiceTitle", "Harbor", "Garden", "Town Hall")
                .param("choiceDescription", "By the sea", "", "").param("maxSelections", "2");
    }

    @Test
    void voteLifecycleIsScopedToThePostAndRound() throws Exception {
        var author = member();
        var voter = member();
        String url = voteDraft(author);
        String actions = "/votes/" + url.substring(7);
        mvc.perform(get("/votes?tab=drafts").session(author)).andExpect(content().string(containsString("Next project")));
        mvc.perform(get("/votes?tab=drafts").session(voter)).andExpect(content().string(not(containsString("Next project"))));
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", "1"))
                .andExpect(status().isNotFound());
        mvc.perform(pollForm(url + "/publish", author)).andExpect(redirectedUrl(url));
        mvc.perform(get("/votes")).andExpect(content().string(containsString("Next project")));
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("preview-choice")))
                .andExpect(content().string(not(containsString("<progress"))));
        mvc.perform(get(url)).andExpect(content().string(containsString("By the sea")))
                .andExpect(content().string(not(containsString("Vote results"))));
        var ids = jdbc.queryForList("SELECT option_id FROM vote_option WHERE vote_id=? ORDER BY sort_order", String.class, url.substring(7));
        mvc.perform(post(actions + "/cast").with(csrf()).param("round", "1").param("option", ids.getFirst()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.toArray(String[]::new)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", "99999999"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.get(0), ids.get(1)))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(url).session(voter)).andExpect(content().string(containsString("Vote results")));
        mvc.perform(get("/").session(voter)).andExpect(status().isOk())
                .andExpect(content().string(containsString("A Minecraft server")))
                .andExpect(content().string(containsString("<progress")))
                .andExpect(content().string(not(containsString(">Sign up</a>"))));
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.getLast()))
                .andExpect(status().is3xxRedirection());
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(0,0,1), jdbc.queryForList(
                "SELECT vote_count FROM vote_option WHERE vote_id=? ORDER BY sort_order", Integer.class, url.substring(7)));
        mvc.perform(post(actions + "/close").session(voter).with(csrf()).param("round", "1")).andExpect(status().isForbidden());
        mvc.perform(post(actions + "/close").session(author).with(csrf()).param("round", "1")).andExpect(status().is3xxRedirection());
        mvc.perform(get(url)).andExpect(content().string(containsString("Vote results")));
        mvc.perform(get("/votes?tab=concluded")).andExpect(content().string(containsString("Next project")));
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.get(0)))
                .andExpect(status().isConflict());
        mvc.perform(post(actions + "/restart").session(author).with(csrf()).param("round", "1").param("confirm", "true"))
                .andExpect(status().is3xxRedirection());
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT SUM(vote_count) FROM vote_option WHERE vote_id=?", Integer.class, url.substring(7)));
        mvc.perform(post(actions + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.get(0)))
                .andExpect(status().isConflict());
    }

    @Test
    void voteDraftValidatesScheduleChoicesAndImageOwnership() throws Exception {
        var owner = member();
        String url = voteDraft(owner);
        mvc.perform(post(url + "/publish").session(owner).with(csrf()).param("revision", "0")
                .param("title", "Poll").param("body", "Pick").param("choiceTitle", "A", "a"))
            .andExpect(model().attributeExists("pollError"));
        mvc.perform(pollForm(url + "/publish", owner).param("image0", "99999999")).andExpect(model().attributeExists("pollError"));
        mvc.perform(pollForm(url + "/publish", owner).param("startAt", "2039-02-01T10:00").param("endAt", "2038-01-01T10:00"))
            .andExpect(model().attributeExists("pollError"));
        var image = new org.springframework.mock.web.MockMultipartFile("file", "dock.webp", "image/webp",
                getClass().getResourceAsStream("/static/images/world/6.webp"));
        mvc.perform(multipart(url + "/media").file(image).session(owner).with(csrf())).andExpect(status().isOk());
        String file = jdbc.queryForObject("SELECT file_id FROM post_file WHERE post_id=?", String.class, url.substring(7));
        mvc.perform(pollForm(url + "/edit", owner).param("image0", file)).andExpect(redirectedUrl(url + "/edit"));
        mvc.perform(get(url + "/edit").session(owner)).andExpect(content().string(containsString("Harbor")));
        mvc.perform(post(url + "/publish").session(owner).with(csrf()).param("revision", "1").param("title", "Scheduled vote")
                .param("body", "Pick").param("choiceTitle", "New dock", "Station").param("image0", file)
                .param("startAt", "2090-01-01T10:00")).andExpect(redirectedUrl(url));
        mvc.perform(get("/votes?tab=pending")).andExpect(content().string(containsString("Scheduled vote")));
        mvc.perform(get(url)).andExpect(content().string(containsString("New dock")))
                .andExpect(content().string(containsString("/media/" + url.substring(7) + "/" + file)));
        mvc.perform(post("/votes/" + url.substring(7) + "/cast").session(owner).with(csrf()).param("round", "1").param("option", "1"))
                .andExpect(status().isConflict());
    }

    @Test
    void singleChoiceEnforcesPermissionsExpiryPrivacyAndPostRemoval() throws Exception {
        var owner = member();
        var voter = member();
        int voterId = latestPlayer();
        String url = voteDraft(owner);
        String id = url.substring(7);
        String endpoint = "/votes/" + id;
        mvc.perform(post(url + "/publish").session(owner).with(csrf()).param("revision", "0")
                .param("title", "Choose one").param("body", "Location").param("choiceTitle", "City", "Port"))
            .andExpect(redirectedUrl(url));
        var ids = jdbc.queryForList("SELECT option_id FROM vote_option WHERE vote_id=? ORDER BY sort_order", String.class, id);
        mvc.perform(get(url).session(voter)).andExpect(content().string(containsString("type=\"radio\"")));
        mvc.perform(post(endpoint + "/cast").session(voter).param("round", "1").param("option", ids.getFirst()))
            .andExpect(status().isForbidden());
        mvc.perform(post(endpoint + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.toArray(String[]::new)))
            .andExpect(status().isBadRequest());
        mvc.perform(post(endpoint + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.getFirst()))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get(url).session(owner)).andExpect(content().string(not(containsString("Vote results"))));
        mvc.perform(post(endpoint + "/retract").session(voter).with(csrf()).param("round", "1"))
            .andExpect(status().is3xxRedirection());
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT SUM(vote_count) FROM vote_option WHERE vote_id=?", Integer.class, id));
        jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id,effect,created_by)
                SELECT ?, permission_id, 'DENY', 1 FROM permission WHERE name='VOTE_CAST'
                """, voterId);
        mvc.perform(post(endpoint + "/cast").session(voter).with(csrf()).param("round", "1").param("option", ids.getFirst()))
            .andExpect(status().isForbidden());
        mvc.perform(get(url + "/update").session(owner)).andExpect(status().isForbidden());
        jdbc.update("UPDATE vote SET end_at=UTC_TIMESTAMP() - INTERVAL 1 MINUTE WHERE vote_id=?", id);
        mvc.perform(get(url)).andExpect(content().string(containsString("Vote results")));
        mvc.perform(post(endpoint + "/restart").session(owner).with(csrf()).param("round", "1")).andExpect(status().isBadRequest());
        mvc.perform(post(endpoint + "/restart").session(voter).with(csrf()).param("round", "1").param("confirm", "true"))
            .andExpect(status().isForbidden());
        mvc.perform(post(url + "/delete").session(owner).with(csrf()).param("revision", "1")).andExpect(redirectedUrl("/feed"));
        mvc.perform(get("/votes?tab=concluded")).andExpect(content().string(not(containsString("Choose one"))));
        mvc.perform(post(endpoint + "/cast").session(owner).with(csrf()).param("round", "1").param("option", ids.getFirst()))
            .andExpect(status().isNotFound());
    }
}
