package com.jobradar.app.service.source;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageJobExtractorTest {

    private static final URI PAGE = URI.create("https://www.acme.com/careers");

    @Test
    void readsSchemaOrgJobPostings() {
        String html = """
                <html><head>
                <meta property="og:site_name" content="Acme Corp">
                <script type="application/ld+json">
                {"@context": "https://schema.org", "@graph": [
                  {"@type": "JobPosting", "title": "Backend Engineer", "url": "/careers/backend",
                   "description": "&lt;p&gt;Build &lt;b&gt;APIs&lt;/b&gt; in Java.&lt;/p&gt;",
                   "datePosted": "2026-12-01",
                   "jobLocation": {"@type": "Place", "address": {"addressLocality": "Lagos", "addressCountry": "NG"}}},
                  {"@type": ["JobPosting"], "title": "Data Analyst", "url": "https://www.acme.com/careers/data",
                   "jobLocationType": "TELECOMMUTE", "hiringOrganization": {"name": "Acme Labs"}}
                ]}
                </script>
                <script type="application/ld+json">{ not valid json </script>
                </head><body><a href="/careers/backend">Backend Engineer</a></body></html>
                """;

        PageJobExtractor.Parsed parsed = PageJobExtractor.parse(html, PAGE);

        assertEquals("Acme Corp", parsed.siteName());
        List<PageJobExtractor.PageJob> jobs = parsed.structured();
        assertEquals(2, jobs.size());
        PageJobExtractor.PageJob backend = jobs.getFirst();
        assertEquals("Backend Engineer", backend.title());
        assertEquals("https://www.acme.com/careers/backend", backend.url());
        assertEquals("Lagos, NG", backend.location());
        assertEquals("Acme Corp", backend.company());
        assertEquals("Build APIs in Java.", backend.description());
        assertEquals("2026-12-01T00:00:00Z", backend.postedAt());
        assertFalse(backend.remote());

        PageJobExtractor.PageJob data = jobs.get(1);
        assertTrue(data.remote());
        assertEquals("Remote", data.location());
        assertEquals("Acme Labs", data.company());
    }

    @Test
    void listsLinksWithTheTextAroundThemSkippingNavigationAndSocialSites() {
        String html = """
                <html><body>
                <nav><a href="/about">About us</a></nav>
                <ul>
                  <li><a href="/careers/123">Senior Backend Engineer</a> <span>Lagos, Nigeria</span></li>
                  <li><a href="/careers/124#apply">Product Designer</a> <span>Remote</span></li>
                  <li><a href="/careers/124">Product Designer</a></li>
                </ul>
                <a href="https://www.linkedin.com/company/acme">Follow us</a>
                <a href="mailto:jobs@acme.com">Email us</a>
                <a href="#top">Back to top</a>
                <a href="https://jobs.partner.com/x">Partner roles</a>
                </body></html>
                """;

        PageJobExtractor.Parsed parsed = PageJobExtractor.parse(html, PAGE);

        assertTrue(parsed.structured().isEmpty());
        List<PageJobExtractor.PageLink> links = parsed.links();
        assertEquals(3, links.size(), links.toString());
        assertEquals("Senior Backend Engineer Lagos, Nigeria", links.get(0).text());
        assertEquals("https://www.acme.com/careers/123", links.get(0).url());
        assertEquals("https://www.acme.com/careers/124", links.get(1).url(), "the #fragment is dropped, so it's one link");
        assertEquals("https://jobs.partner.com/x", links.get(2).url());

        String list = parsed.linkList();
        assertTrue(list.contains("1. Senior Backend Engineer Lagos, Nigeria -> https://www.acme.com/careers/123"), list);
    }

    @Test
    void fingerprintIgnoresScriptsButNotNewJobs() {
        String before = "<body><script>var t=1</script><a href='/careers/1'>Engineer</a></body>";
        String sameJobs = "<body><script>var t=2</script><a href='/careers/1'>Engineer</a></body>";
        String newJob = "<body><a href='/careers/1'>Engineer</a><p><a href='/careers/2'>Designer</a></p></body>";

        String print = PageJobExtractor.parse(before, PAGE).fingerprint();

        assertEquals(print, PageJobExtractor.parse(sameJobs, PAGE).fingerprint());
        assertNotEquals(print, PageJobExtractor.parse(newJob, PAGE).fingerprint());
    }

    @Test
    void jobDescriptionPrefersStructuredDataThenTheMainText() {
        URI job = URI.create("https://www.acme.com/careers/123");
        String structured = """
                <script type="application/ld+json">{"@type": "JobPosting", "title": "Engineer",
                 "description": "Write Kotlin."}</script><main>Other text</main>""";
        String plain = """
                <html><body><nav>Home Jobs</nav><main><h1>Engineer</h1><p>You will write Go and run Postgres.</p>
                </main><footer>© Acme</footer></body></html>""";

        assertEquals("Write Kotlin.", PageJobExtractor.jobDescription(structured, job));
        assertEquals("Engineer You will write Go and run Postgres.", PageJobExtractor.jobDescription(plain, job));
    }

    @Test
    void namesTheCompanyFromTheAddressWhenThePageDoesnt() {
        assertEquals("Acme", PageJobExtractor.parse("<body></body>", URI.create("https://careers.acme.co.uk/")).siteName());
    }

    @Test
    void absoluteKeepsOnlyWebLinks() {
        assertEquals("https://www.acme.com/jobs/1", PageJobExtractor.absolute(PAGE, "jobs/1"));
        assertNull(PageJobExtractor.absolute(PAGE, "javascript:void(0)"));
        assertNull(PageJobExtractor.absolute(PAGE, "tel:+123"));
    }
}
