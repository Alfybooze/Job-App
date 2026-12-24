package com.jobradar.app.service.source;

import com.jobradar.app.model.CareerPage;
import com.jobradar.app.repository.CareerPageRepository;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CareerPageReaderTest {

    private static final URI PAGE = URI.create("https://acme.com/careers/");
    private static final String HTML = """
            <html><body><ul>
              <li><a href="/careers/1">Backend Engineer</a> Lagos</li>
              <li><a href="/careers/2">Designer</a> Remote</li>
              <li><a href="/teams">All teams</a></li>
            </ul></body></html>""";

    /** Picks what it's told to, and counts how often it's asked. */
    static class FakePicker implements JobLinkPicker {
        List<Pick> picks = List.of();
        RuntimeException fail;
        int calls;

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public List<Pick> pick(String pageUrl, String linkList) {
            calls++;
            if (fail != null) {
                throw fail;
            }
            return picks;
        }
    }

    private final CareerPageRepository repo = mock(CareerPageRepository.class);
    private final PageDownloader downloader = mock(PageDownloader.class);
    private final FakePicker picker = new FakePicker();
    private final CareerPageReader reader = new CareerPageReader(repo, downloader, picker);

    CareerPageReaderTest() {
        when(repo.findByUrl(anyString())).thenReturn(Optional.empty());
        when(repo.save(any())).thenAnswer(inv -> {
            CareerPage p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(42L);
            }
            return p;
        });
        when(downloader.allowedByRobots(any())).thenReturn(true);
        when(downloader.download(URI.create("https://acme.com/careers/1")))
                .thenReturn(Optional.of("<main><p>Java, Spring Boot and Postgres.</p></main>"));
        when(downloader.download(URI.create("https://acme.com/careers/2"))).thenReturn(Optional.empty());
    }

    @Test
    void picksJobsByLinkNumberGettingTitleLocationAndDescription() {
        picker.picks = List.of(
                new JobLinkPicker.Pick(1, "Backend Engineer", "Lagos", false),
                new JobLinkPicker.Pick(2, "Designer", "Remote", false),
                new JobLinkPicker.Pick(99, "Made-up job", "", false));   // not on the page

        CareerBoardClient.CheckedBoard checked = reader.read(PAGE, HTML).orElseThrow();

        assertEquals("page:42", checked.board().spec());
        List<FetchedJob> jobs = checked.jobs();
        assertEquals(2, jobs.size(), "the made-up link number is dropped");
        FetchedJob backend = jobs.getFirst();
        assertEquals("page:42", backend.source());
        assertEquals("Backend Engineer", backend.title());
        assertEquals("Lagos", backend.location());
        assertEquals("https://acme.com/careers/1", backend.url());
        assertEquals("Acme", backend.company());
        assertEquals("Java, Spring Boot and Postgres.", backend.description(), "read from the job's own page");
        assertTrue(jobs.get(1).remote(), "\"Remote\" as the location means remote");
        assertEquals(null, jobs.get(1).description(), "its page couldn't be opened");
    }

    @Test
    void aPageWithNoJobsIsNotSaved() {
        picker.picks = List.of();

        assertTrue(reader.read(PAGE, HTML).isEmpty());
        verify(repo, never()).save(any());
    }

    @Test
    void anUnchangedPageReusesItsJobsWithoutAskingAgain() {
        picker.picks = List.of(new JobLinkPicker.Pick(1, "Backend Engineer", "Lagos", false));
        CareerPage page = new CareerPage();
        page.setId(42L);
        page.setUrl("https://acme.com/careers");

        List<PageJobExtractor.PageJob> first = reader.extract(page, PAGE, HTML);
        List<PageJobExtractor.PageJob> second = reader.extract(page, PAGE, HTML);

        assertEquals(1, picker.calls);
        assertEquals(first, second);
        assertEquals("Java, Spring Boot and Postgres.", second.getFirst().description());
    }

    @Test
    void aChangedPageKeepsDescriptionsAlreadyRead() {
        picker.picks = List.of(new JobLinkPicker.Pick(1, "Backend Engineer", "Lagos", false));
        CareerPage page = new CareerPage();
        reader.extract(page, PAGE, HTML);
        when(downloader.download(URI.create("https://acme.com/careers/1"))).thenReturn(Optional.empty());

        List<PageJobExtractor.PageJob> again = reader.extract(page, PAGE, HTML.replace("Designer", "Senior Designer"));

        assertEquals(2, picker.calls);
        assertEquals("Java, Spring Boot and Postgres.", again.getFirst().description());
    }

    @Test
    void whenTheAiFailsTheScanKeepsWhatItHad() {
        when(repo.findById(42L)).thenReturn(Optional.of(savedPage()));
        when(downloader.download(URI.create("https://acme.com/careers"))).thenReturn(Optional.of(HTML));
        picker.fail = new JobLinkPicker.PickFailedException("down", null);

        assertTrue(reader.fetch(new CareerBoard(CareerBoard.Platform.PAGE, "42")).isEmpty());
        verify(repo, never()).save(any());
    }

    @Test
    void structuredDataNeedsNoAi() {
        String html = """
                <script type="application/ld+json">{"@type": "JobPosting", "title": "QA Engineer",
                 "url": "/careers/qa", "description": "Test things."}</script>""";

        List<FetchedJob> jobs = reader.read(PAGE, html).orElseThrow().jobs();

        assertEquals(0, picker.calls);
        assertEquals("QA Engineer", jobs.getFirst().title());
        assertEquals("Test things.", jobs.getFirst().description());
    }

    @Test
    void normalizesAddressesSoAPageIsStoredOnce() {
        assertEquals("https://acme.com/careers", CareerPageReader.normalize(URI.create("HTTPS://ACME.com/careers/#top")));
        assertEquals("http://acme.com/jobs?team=eng", CareerPageReader.normalize(URI.create("http://acme.com/jobs?team=eng")));
    }

    private static CareerPage savedPage() {
        CareerPage page = new CareerPage();
        page.setId(42L);
        page.setUrl("https://acme.com/careers");
        return page;
    }
}
