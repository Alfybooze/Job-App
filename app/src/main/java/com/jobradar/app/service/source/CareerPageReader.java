package com.jobradar.app.service.source;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobradar.app.model.CareerPage;
import com.jobradar.app.repository.CareerPageRepository;
import com.jobradar.app.service.source.CareerBoard.Platform;
import com.jobradar.app.service.source.PageJobExtractor.PageJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the jobs on a company careers page that isn't on a known job board platform. Uses the page's schema.org
 * JobPosting data when it has some, and otherwise has {@link JobLinkPicker} pick the openings from its links.
 * A page that hasn't changed since last time isn't read again: its stored jobs are reused.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CareerPageReader {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<PageJob>> JOB_LIST = new TypeReference<>() {
    };

    private final CareerPageRepository pages;
    private final PageDownloader downloader;
    private final JobLinkPicker picker;

    /**
     * Reads a page the user just linked to, whose HTML has been downloaded. Remembers it if it has jobs.
     *
     * @return the page as a board, with its jobs; empty if no jobs were found on it
     */
    public Optional<CareerBoardClient.CheckedBoard> read(URI uri, String html) {
        String url = normalize(uri);
        CareerPage page = pages.findByUrl(url).orElseGet(() -> {
            CareerPage p = new CareerPage();
            p.setUrl(url);
            return p;
        });
        List<PageJob> jobs;
        try {
            jobs = extract(page, uri, html);
        } catch (JobLinkPicker.PickFailedException e) {
            log.warn("Could not read the jobs on {}: {}", url, e.getMessage());
            return Optional.empty();
        }
        if (jobs.isEmpty()) {
            return Optional.empty();
        }
        page = pages.save(page);
        CareerBoard board = new CareerBoard(Platform.PAGE, String.valueOf(page.getId()));
        return Optional.of(new CareerBoardClient.CheckedBoard(board, toFetched(board, jobs)));
    }

    /** All jobs on a saved careers page right now, or empty if it can't be read this time. */
    public Optional<List<FetchedJob>> fetch(CareerBoard board) {
        Optional<CareerPage> found = parseId(board).flatMap(pages::findById);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        CareerPage page = found.get();
        URI uri = URI.create(page.getUrl());
        if (!downloader.allowedByRobots(uri)) {
            log.info("Skipping {}: its robots.txt asks bots not to read it", page.getUrl());
            return Optional.empty();
        }
        Optional<String> html = downloader.download(uri);
        if (html.isEmpty()) {
            return Optional.empty();
        }
        try {
            List<PageJob> jobs = extract(page, uri, html.get());
            pages.save(page);
            return Optional.of(toFetched(board, jobs));
        } catch (JobLinkPicker.PickFailedException e) {
            log.warn("Could not read the jobs on {} (will retry next scan): {}", page.getUrl(), e.getMessage());
            return Optional.empty();
        }
    }

    /** The page's address, for showing it; empty if the board isn't a saved page. */
    public Optional<String> urlOf(CareerBoard board) {
        return parseId(board).flatMap(pages::findById).map(CareerPage::getUrl);
    }

    /**
     * The jobs on the page, from structured data, the stored result if the page hasn't changed, or the picker.
     * Updates the page's fingerprint and stored jobs, without saving it.
     */
    List<PageJob> extract(CareerPage page, URI uri, String html) {
        PageJobExtractor.Parsed parsed = PageJobExtractor.parse(html, uri);
        if (parsed.fingerprint().equals(page.getFingerprint()) && page.getJobsJson() != null) {
            Optional<List<PageJob>> stored = decode(page.getJobsJson());
            if (stored.isPresent()) {
                page.setCheckedAt(Instant.now());
                return stored.get();
            }
        }
        List<PageJob> jobs = parsed.structured().isEmpty()
                ? withDescriptions(pick(uri, parsed), decode(page.getJobsJson()).orElse(List.of()))
                : parsed.structured();
        page.setFingerprint(parsed.fingerprint());
        page.setJobsJson(encode(jobs));
        page.setCheckedAt(Instant.now());
        return jobs;
    }

    private List<PageJob> pick(URI uri, PageJobExtractor.Parsed parsed) {
        if (!picker.isEnabled() || parsed.links().isEmpty()) {
            return List.of();
        }
        Map<Integer, PageJobExtractor.PageLink> byNumber = new LinkedHashMap<>();
        parsed.links().forEach(l -> byNumber.put(l.number(), l));
        Map<String, PageJob> jobs = new LinkedHashMap<>();
        for (JobLinkPicker.Pick p : picker.pick(uri.toString(), parsed.linkList())) {
            PageJobExtractor.PageLink link = byNumber.get(p.link());
            if (link == null) {
                continue;   // not a number from the list
            }
            String title = p.title() == null || p.title().isBlank() ? link.text() : p.title().strip();
            String location = p.location() == null || p.location().isBlank() ? null : p.location().strip();
            boolean remote = p.remote() || (location != null && location.toLowerCase(Locale.ROOT).contains("remote"));
            jobs.putIfAbsent(link.url(), new PageJob(title, link.url(), parsed.siteName(), location, remote,
                    null, null));
        }
        return List.copyOf(jobs.values());
    }

    /**
     * Fills in each job's description from its own page, so the AI can score it against the user's resume on more
     * than its title. Descriptions read last time are reused; at most {@link #MAX_JOB_PAGES} pages are opened.
     */
    private List<PageJob> withDescriptions(List<PageJob> jobs, List<PageJob> previous) {
        Map<String, String> known = new LinkedHashMap<>();
        previous.forEach(p -> {
            if (p.description() != null && !p.description().isBlank()) {
                known.put(p.url(), p.description());
            }
        });
        List<PageJob> result = new ArrayList<>();
        int opened = 0;
        for (PageJob j : jobs) {
            String description = known.get(j.url());
            if (description == null && opened < MAX_JOB_PAGES) {
                opened++;
                description = readDescription(j.url());
            }
            result.add(description == null ? j : new PageJob(j.title(), j.url(), j.company(), j.location(),
                    j.remote(), description, j.postedAt()));
        }
        return result;
    }

    /** New jobs whose own pages are opened per read; the rest get theirs on later reads. */
    static final int MAX_JOB_PAGES = 30;

    private String readDescription(String url) {
        try {
            URI uri = URI.create(url);
            if (!downloader.allowedByRobots(uri)) {
                return null;
            }
            return downloader.download(uri)
                    .map(html -> PageJobExtractor.jobDescription(html, uri))
                    .filter(d -> !d.isBlank())
                    .orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static List<FetchedJob> toFetched(CareerBoard board, List<PageJob> jobs) {
        List<FetchedJob> fetched = new ArrayList<>();
        for (PageJob j : jobs) {
            fetched.add(new FetchedJob(board.spec(), PageJobExtractor.sha256(j.url()), j.title(), j.company(),
                    j.location(), j.url(), j.description(), List.of(), j.remote(), parseInstant(j.postedAt())));
        }
        return fetched;
    }

    /** Lower-case scheme and host, no fragment and no trailing slash, so one page is stored once. */
    static String normalize(URI uri) {
        URI u = URI.create(PageJobExtractor.withoutFragment(uri));
        String scheme = u.getScheme() == null ? "https" : u.getScheme().toLowerCase(Locale.ROOT);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        if (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        String port = u.getPort() == -1 ? "" : ":" + u.getPort();
        return scheme + "://" + host + port + path + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
    }

    private static Optional<Long> parseId(CareerBoard board) {
        if (!board.isPage()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(board.slug()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String encode(List<PageJob> jobs) {
        try {
            return JSON.writeValueAsString(jobs);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static Optional<List<PageJob>> decode(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JSON.readValue(json, JOB_LIST));
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    private static Instant parseInstant(String s) {
        try {
            return s == null ? null : Instant.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
