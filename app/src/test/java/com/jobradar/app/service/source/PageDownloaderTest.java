package com.jobradar.app.service.source;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageDownloaderTest {

    @Test
    void robotsTxtRulesForEveryone() {
        String robots = """
                User-agent: *
                Disallow: /admin
                Disallow: /careers/private
                Allow: /careers/private/open$
                """;

        assertTrue(PageDownloader.robotsAllow(robots, "/careers"));
        assertFalse(PageDownloader.robotsAllow(robots, "/admin/users"));
        assertFalse(PageDownloader.robotsAllow(robots, "/careers/private/x"));
        assertTrue(PageDownloader.robotsAllow(robots, "/careers/private/open"), "the longer Allow wins");
    }

    @Test
    void aGroupForJobRadarReplacesTheGeneralOne() {
        String robots = """
                User-agent: *
                Disallow: /

                User-agent: JobRadar
                Disallow: /internal
                """;

        assertTrue(PageDownloader.robotsAllow(robots, "/careers"));
        assertFalse(PageDownloader.robotsAllow(robots, "/internal/x"));
    }

    @Test
    void wildcardsAndEmptyDisallow() {
        assertFalse(PageDownloader.robotsAllow("User-agent: *\nDisallow: /*.pdf$", "/files/a.pdf"));
        assertTrue(PageDownloader.robotsAllow("User-agent: *\nDisallow: /*.pdf$", "/files/a.pdf.html"));
        assertTrue(PageDownloader.robotsAllow("User-agent: *\nDisallow:", "/anything"));
        assertTrue(PageDownloader.robotsAllow("User-agent: Googlebot\nDisallow: /", "/careers"), "rules for others");
    }
}
