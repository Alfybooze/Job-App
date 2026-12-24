package com.jobradar.app.controller;

import com.jobradar.app.model.AppUser;
import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.service.ResumeReader;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders every signed-in page with sample data, so a broken template fails the build instead of the
 * browser. The output is written to target/rendered/ for a quick look.
 */
class TemplateRenderTest {

    /** Shows careers page 9 as https://careers.example.com/jobs. */
    private static final com.jobradar.app.service.BoardLinks BOARD_LINKS = boardLinks();

    private static com.jobradar.app.service.BoardLinks boardLinks() {
        var reader = org.mockito.Mockito.mock(com.jobradar.app.service.source.CareerPageReader.class);
        org.mockito.Mockito.when(reader.urlOf(org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Optional.of("https://careers.example.com/jobs"));
        return new com.jobradar.app.service.BoardLinks(reader);
    }

    @Test
    void everyPageRenders() throws IOException {
        AppUser user = new AppUser();
        user.setId(1L);
        user.setName("Alex Smith");
        user.setEmail("alex@example.com");
        user.setResumeText("Alex Smith\nBackend developer\n\nExperience\nAcme Ltd, 2023-now: Java, Spring Boot, Postgres.");
        user.setResumeFileName("alex-smith-resume.pdf");
        user.setResumeUploadedAt(Instant.parse("2026-12-04T09:30:00Z"));

        JobSearch search = new JobSearch();
        search.setId(1L);
        search.setUser(user);
        search.setKeywords("backend, java, spring boot");
        search.setExcludeKeywords("php");
        search.setLocation("London");
        search.setSites("greenhouse:anthropic, ashby:notion, page:9");
        JobSearch paused = new JobSearch();
        paused.setId(2L);
        paused.setUser(user);
        paused.setKeywords("kotlin");
        paused.setIncludeRemote(true);
        paused.setActive(false);

        List<JobMatch> matches = List.of(
                match(1, search, "Senior Backend Engineer, Platform", "Anthropic", "San Francisco, CA", false, 92,
                        "Core Java and Spring Boot experience lines up with the platform team's stack."),
                match(2, search, "Software Engineer, Payments", "Notion", null, true, 64,
                        "Good backend overlap; role leans on TypeScript, which the profile doesn't mention."),
                match(3, search, "iOS Engineer", "Notion", "New York, NY", false, 18,
                        "Mobile Swift role; profile is backend Java."),
                match(4, search, "Java Developer", "Acme", "London", false, null, null));

        Map<String, Object> base = Map.of("user", user, "searchCount", 2L, "matchCount", 4L,
                "aiEnabled", true, "mailEnabled", true);

        render("dashboard", base, Map.of("page", "dashboard", "activeSearchCount", 1L, "newMatchCount", 3L,
                "topMatches", matches, "hasSearches", true, "message", "Scan started. Refresh in a minute."));
        var groups = new com.jobradar.app.service.SuggestedBoards().current(com.jobradar.app.service.Region.AFRICA);
        var tabs = SuggestionTab.of(search.boardList(), BOARD_LINKS, groups);
        render("search-new", base, Map.of("page", "new-search", "searchForm", new SearchForm(),
                "suggestionTabs", tabs, "shuffleWait", 120L, "suggestionTz", "Africa/Lagos",
                "error", "\"https://www.linkedin.com/jobs\" is not a public job site JobRadar can search."));
        render("search-new", base, Map.of("page", "new-search", "searchForm", new SearchForm(), "saving", true,
                "suggestionTabs", SuggestionTab.of(List.of(), BOARD_LINKS, groups), "shuffleWait", 120L), "search-new-saving");
        render("search-new", base, Map.of("page", "searches", "searchForm", SearchForm.from(search, BOARD_LINKS::url),
                "suggestionTabs", tabs, "shuffleWait", 120L), "search-edit");
        render("searches", base, Map.of("page", "searches", "searches", List.of(search, paused),
                "sources", List.of("remotive", "arbeitnow", "remoteok"), "boardLinks", BOARD_LINKS,
                "message", "Search saved. 3 match your keywords.", "searchSaved", true));
        render("matches", base, Map.of("page", "matches", "matches", matches));
        Map<String, Object> upload = Map.of("resumeAccept", ResumeReader.ACCEPT, "resumeMaxBytes", ResumeReader.MAX_BYTES);
        Map<String, Object> settings = new java.util.HashMap<>(upload);
        settings.putAll(Map.of("page", "settings", "resumeSaved", true,
                "resumeNote", "The AI is re-scoring your matches against this resume; refresh the Matches page in a minute."));
        render("settings", base, settings);
        AppUser noResume = new AppUser();
        noResume.setName("Alex Smith");
        noResume.setEmail("alex@example.com");
        Map<String, Object> empty = new java.util.HashMap<>(upload);
        empty.putAll(Map.of("page", "settings", "user", noResume, "error", "\"photo.png\" isn't a PDF or Word document."));
        render("settings", base, empty, "settings-empty");
        render("login", Map.of(), Map.of());

        // A brand-new user: no searches, no resume, email off.
        AppUser fresh = new AppUser();
        fresh.setEmail("new@example.com");
        render("dashboard", Map.of("user", fresh, "searchCount", 0L, "matchCount", 0L, "aiEnabled", false,
                        "mailEnabled", false),
                Map.of("page", "dashboard", "activeSearchCount", 0L, "newMatchCount", 0L, "topMatches", List.of(),
                        "hasSearches", false), "dashboard-empty");
    }

    private void render(String template, Map<String, Object> base, Map<String, Object> extra) throws IOException {
        render(template, base, extra, template);
    }

    /** Serves one template with the given model, through a real Spring MVC request so th:field works. */
    @Controller
    static class PageController {
        Map<String, Object> model = Map.of();
        String view;

        @GetMapping("/render")
        String render(Model m) {
            m.addAllAttributes(model);
            return view;
        }
    }

    private final PageController pages = new PageController();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(pages).setViewResolvers(viewResolver()).build();

    private void render(String template, Map<String, Object> base, Map<String, Object> extra, String outName)
            throws IOException {
        Map<String, Object> model = new java.util.HashMap<>(base);
        model.putAll(extra);
        pages.model = model;
        pages.view = template;
        String html;
        try {
            html = mvc.perform(MockMvcRequestBuilders.get("/render")).andReturn().getResponse().getContentAsString();
        } catch (Exception e) {
            throw new AssertionError(template + " failed to render", e);
        }
        assertTrue(html.contains("</html>"), template + " rendered completely");
        if (outName.equals("settings")) {
            assertTrue(html.contains("saved-badge just-saved") && html.contains("alex-smith-resume.pdf")
                            && html.contains(">PDF<") && html.contains("Uploaded 4 Dec 2026"),
                    "saved resume shows its name, type, date and the tick");
            assertTrue(html.contains("id=\"resume-replace\"") && html.contains("form=\"resume-delete\""),
                    "saved resume can be replaced or removed");
        }
        if (outName.equals("settings-empty")) {
            assertTrue(html.contains("id=\"resume-drop\"") && html.contains("enctype=\"multipart/form-data\""),
                    "no resume yet shows the upload drop zone");
        }
        if (outName.equals("search-edit")) {
            assertTrue(html.contains("Save changes") && html.contains("name=\"editId\" value=\"1\""),
                    "edit form is filled in");
            assertTrue(html.contains("data-tab=\"Last used\"") && html.contains("data-tab=\"Crypto &amp; web3\""),
                    "suggestion tabs are shown");
        }

        Path out = Path.of("target", "rendered");
        Files.createDirectories(out);
        // Make links relative so the saved files open straight from disk.
        Files.writeString(out.resolve(outName + ".html"), html.replace("href=\"/style.css\"", "href=\"style.css\""));
        Files.copy(Path.of("src/main/resources/static/style.css"), out.resolve("style.css"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static JobMatch match(long id, JobSearch search, String title, String company, String location,
                                  boolean remote, Integer fit, String reason) {
        JobPosting p = new JobPosting();
        p.setTitle(title);
        p.setCompany(company);
        p.setLocation(location);
        p.setRemote(remote);
        p.setUrl("https://example.com/jobs/" + id);
        p.setSource("greenhouse:anthropic");
        JobMatch m = new JobMatch();
        m.setId(id);
        m.setSearch(search);
        m.setPosting(p);
        m.setScore(4);
        m.setMatchedKeywords("java, spring boot");
        m.setAiFit(fit);
        m.setAiReason(reason);
        m.setMatchedAt(Instant.parse("2026-12-04T09:30:00Z"));
        return m;
    }

    private static ThymeleafViewResolver viewResolver() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        ThymeleafViewResolver viewResolver = new ThymeleafViewResolver();
        viewResolver.setTemplateEngine(engine);
        viewResolver.setCharacterEncoding("UTF-8");
        return viewResolver;
    }
}
