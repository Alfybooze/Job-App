package com.jobradar.app.service.source;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.service.source.CareerBoard.Platform;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads company job boards hosted on Greenhouse, Lever or Ashby through their public APIs.
 * Also works out which board a link points to: either a board link itself (jobs.lever.co/acme)
 * or a company careers page that links to its board (anthropic.com/jobs).
 */
@Slf4j
@Component
public class CareerBoardClient {

    /** Thrown when a link isn't a public job board we can read. The message is shown to the user. */
    public static class UnsupportedSiteException extends RuntimeException {
        public UnsupportedSiteException(String message) {
            super(message);
        }
    }

    private static final Map<Platform, List<Pattern>> BOARD_LINKS = Map.of(
            Platform.GREENHOUSE, List.of(
                    Pattern.compile("(?:boards|job-boards)(?:\\.eu)?\\.greenhouse\\.io/(?:embed/job_board(?:/js)?\\?for=)?([A-Za-z0-9_-]+)"),
                    Pattern.compile("boards-api\\.greenhouse\\.io/v1/boards/([A-Za-z0-9_-]+)")),
            Platform.LEVER, List.of(Pattern.compile("jobs\\.lever\\.co/([A-Za-z0-9_.-]+)")),
            Platform.ASHBY, List.of(Pattern.compile("jobs\\.ashbyhq\\.com/([A-Za-z0-9_.-]+)")));

    /** Path segments that appear in board links but aren't company ids. */
    private static final Set<String> NOT_SLUGS = Set.of("embed", "v1", "api", "static", "assets", "favicon.ico");

    /** Sites people expect to work but that have no public jobs API and forbid automated searching. */
    private static final Map<String, String> CLOSED_SITES = new LinkedHashMap<>();

    static {
        CLOSED_SITES.put("linkedin.com", "LinkedIn has no public jobs API and doesn't allow automated searches. "
                + "Use the LinkedIn link next to each saved search instead.");
        CLOSED_SITES.put("careers.google.com", "Google Careers has no public jobs API.");
        CLOSED_SITES.put("google.com", "Google Careers has no public jobs API.");
        CLOSED_SITES.put("indeed.com", "Indeed has no public jobs API and doesn't allow automated searches.");
        CLOSED_SITES.put("glassdoor.com", "Glassdoor has no public jobs API and doesn't allow automated searches.");
        CLOSED_SITES.put("ziprecruiter.com", "ZipRecruiter has no public jobs API.");
        CLOSED_SITES.put("monster.com", "Monster has no public jobs API.");
    }

    private static final int MAX_PAGE_BYTES = 3 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private final RestClient api;
    private final HttpClient pages = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER) // followed by hand so every hop is checked
            .build();

    public CareerBoardClient(RestClient jobSourceRestClient) {
        this.api = jobSourceRestClient;
    }

    /**
     * Works out which public job board a link points to and checks that it can be read.
     *
     * @return the board and the jobs currently on it
     * @throws UnsupportedSiteException if the link isn't a public job board we can read
     */
    public CheckedBoard resolve(String link) {
        URI uri = toUri(link);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> closed : CLOSED_SITES.entrySet()) {
            if (host.equals(closed.getKey()) || host.endsWith("." + closed.getKey())) {
                throw notPublic(link, closed.getValue());
            }
        }

        Optional<CareerBoard> board = findBoardIn(uri.toString());
        if (board.isEmpty()) {
            board = findBoardOnPage(uri);
        }
        if (board.isEmpty()) {
            // Companies often link their board only from /careers or /jobs.
            for (String path : List.of("/careers", "/jobs")) {
                if (!path.equals(uri.getPath())) {
                    board = findBoardOnPage(uri.resolve(path));
                    if (board.isPresent()) {
                        break;
                    }
                }
            }
        }
        CareerBoard found = board.orElseThrow(() -> notPublic(link,
                "No Greenhouse, Lever or Ashby job board was found there."));

        List<FetchedJob> jobs = fetch(found)
                .orElseThrow(() -> notPublic(link, "Its job board (" + found.label() + ") could not be read."));
        return new CheckedBoard(found, jobs);
    }

    public record CheckedBoard(CareerBoard board, List<FetchedJob> jobs) {
    }

    /** All open jobs on a board, or empty if the board doesn't exist or can't be read. */
    public Optional<List<FetchedJob>> fetch(CareerBoard board) {
        try {
            List<FetchedJob> jobs = switch (board.platform()) {
                case GREENHOUSE -> fetchGreenhouse(board);
                case LEVER -> fetchLever(board);
                case ASHBY -> fetchAshby(board);
            };
            return Optional.of(jobs);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("Reading {} failed: {}", board.spec(), NestedExceptionUtils.getMostSpecificCause(e).toString());
            return Optional.empty();
        }
    }

    // --- Working out the board ---

    private static URI toUri(String link) {
        String s = link == null ? "" : link.strip();
        if (!s.matches("(?i)https?://.*")) {
            s = "https://" + s;
        }
        try {
            URI uri = new URI(s);
            if (uri.getHost() == null || !uri.getHost().contains(".")) {
                throw notPublic(link, "That doesn't look like a web address.");
            }
            return uri;
        } catch (URISyntaxException e) {
            throw notPublic(link, "That doesn't look like a web address.");
        }
    }

    /** Finds board links in text and returns the one mentioned most often. */
    static Optional<CareerBoard> findBoardIn(String text) {
        Map<CareerBoard, Integer> counts = new LinkedHashMap<>();
        BOARD_LINKS.forEach((platform, patterns) -> {
            for (Pattern p : patterns) {
                Matcher m = p.matcher(text);
                while (m.find()) {
                    String slug = m.group(1);
                    if (!NOT_SLUGS.contains(slug.toLowerCase(Locale.ROOT))) {
                        CareerBoard.of(platform, slug).ifPresent(b -> counts.merge(b, 1, Integer::sum));
                    }
                }
            }
        });
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey);
    }

    private Optional<CareerBoard> findBoardOnPage(URI uri) {
        try {
            return downloadPage(uri).flatMap(CareerBoardClient::findBoardIn);
        } catch (IOException e) {
            log.debug("Could not read {}: {}", uri, e.getMessage());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    /**
     * Downloads a page the user linked to. Because the address comes from a user, every hop is checked
     * so the server can't be pointed at itself or the private network.
     */
    private Optional<String> downloadPage(URI uri) throws IOException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isPublicWebAddress(current)) {
                return Optional.empty();
            }
            HttpRequest request = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "Mozilla/5.0 (compatible; JobRadar/0.1; job alert bot)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = pages.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                response.body().close();
                Optional<String> location = response.headers().firstValue("location");
                if (location.isEmpty()) {
                    return Optional.empty();
                }
                current = current.resolve(location.get());
                continue;
            }
            try (InputStream body = response.body()) {
                if (status != 200) {
                    return Optional.empty();
                }
                return Optional.of(new String(body.readNBytes(MAX_PAGE_BYTES), StandardCharsets.UTF_8));
            }
        }
        return Optional.empty();
    }

    private static boolean isPublicWebAddress(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            return false;
        }
        if (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
            return addresses.length > 0 && Arrays.stream(addresses).allMatch(CareerBoardClient::isPublicAddress);
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean isPublicAddress(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet6Address) {
            return (b[0] & 0xfe) != 0xfc; // fc00::/7, unique local
        }
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        return first != 0 && !(first == 100 && second >= 64 && second <= 127); // 100.64.0.0/10, carrier-grade NAT
    }

    private static UnsupportedSiteException notPublic(String link, String why) {
        return new UnsupportedSiteException("\"" + link.strip() + "\" is not a public job site JobRadar can search. " + why);
    }

    // --- Reading boards ---

    private List<FetchedJob> fetchGreenhouse(CareerBoard board) {
        GreenhouseResponse response = api.get()
                .uri("https://boards-api.greenhouse.io/v1/boards/{slug}/jobs?content=true", board.slug())
                .retrieve()
                .body(GreenhouseResponse.class);
        if (response == null || response.jobs() == null) {
            return List.of();
        }
        List<FetchedJob> jobs = new ArrayList<>();
        for (GreenhouseJob j : response.jobs()) {
            if (j.absoluteUrl() == null) {
                continue;
            }
            String location = j.location() == null ? null : j.location().name();
            List<String> tags = j.departments() == null ? List.of()
                    : j.departments().stream().map(Named::name).filter(n -> n != null && !n.isBlank()).toList();
            jobs.add(new FetchedJob(board.spec(), String.valueOf(j.id()), j.title(),
                    j.companyName() != null ? j.companyName() : board.slug(),
                    location, j.absoluteUrl(),
                    // Greenhouse escapes the HTML ("&lt;p&gt;"), so unescape it before stripping tags.
                    Text.htmlToPlain(Text.unescapeHtml(j.content()), JobPosting.MAX_DESCRIPTION),
                    tags, mentionsRemote(location),
                    parseInstant(j.firstPublished() != null ? j.firstPublished() : j.updatedAt())));
        }
        return jobs;
    }

    private List<FetchedJob> fetchLever(CareerBoard board) {
        LeverPosting[] postings = api.get()
                .uri("https://api.lever.co/v0/postings/{slug}?mode=json", board.slug())
                .retrieve()
                .body(LeverPosting[].class);
        if (postings == null) {
            return List.of();
        }
        List<FetchedJob> jobs = new ArrayList<>();
        for (LeverPosting p : postings) {
            if (p.id() == null || p.hostedUrl() == null) {
                continue;
            }
            LeverCategories c = p.categories();
            String location = c == null ? null : c.location();
            List<String> tags = c == null ? List.of() : java.util.stream.Stream.of(c.team(), c.commitment())
                    .filter(s -> s != null && !s.isBlank()).toList();
            jobs.add(new FetchedJob(board.spec(), p.id(), p.text(), board.slug(), location, p.hostedUrl(),
                    Text.truncate(p.descriptionPlain(), JobPosting.MAX_DESCRIPTION), tags,
                    "remote".equalsIgnoreCase(p.workplaceType()) || mentionsRemote(location),
                    p.createdAt() == null ? null : Instant.ofEpochMilli(p.createdAt())));
        }
        return jobs;
    }

    private List<FetchedJob> fetchAshby(CareerBoard board) {
        AshbyResponse response = api.get()
                .uri("https://api.ashbyhq.com/posting-api/job-board/{slug}", board.slug())
                .retrieve()
                .body(AshbyResponse.class);
        if (response == null || response.jobs() == null) {
            return List.of();
        }
        List<FetchedJob> jobs = new ArrayList<>();
        for (AshbyJob j : response.jobs()) {
            if (j.id() == null || j.jobUrl() == null || Boolean.FALSE.equals(j.isListed())) {
                continue;
            }
            List<String> tags = java.util.stream.Stream.of(j.department(), j.team(), j.employmentType())
                    .filter(s -> s != null && !s.isBlank()).distinct().toList();
            jobs.add(new FetchedJob(board.spec(), j.id(), j.title(), board.slug(), j.location(), j.jobUrl(),
                    Text.truncate(j.descriptionPlain(), JobPosting.MAX_DESCRIPTION), tags,
                    Boolean.TRUE.equals(j.isRemote()) || "remote".equalsIgnoreCase(j.workplaceType()),
                    parseInstant(j.publishedAt())));
        }
        return jobs;
    }

    private static boolean mentionsRemote(String location) {
        return location != null && location.toLowerCase(Locale.ROOT).contains("remote");
    }

    private static Instant parseInstant(String s) {
        if (s == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    record GreenhouseResponse(List<GreenhouseJob> jobs) {
    }

    record GreenhouseJob(
            long id,
            String title,
            @JsonProperty("absolute_url") String absoluteUrl,
            @JsonProperty("company_name") String companyName,
            Named location,
            String content,
            List<Named> departments,
            @JsonProperty("first_published") String firstPublished,
            @JsonProperty("updated_at") String updatedAt) {
    }

    record Named(String name) {
    }

    record LeverPosting(String id, String text, String hostedUrl, LeverCategories categories,
                        String descriptionPlain, Long createdAt, String workplaceType) {
    }

    record LeverCategories(String location, String team, String commitment) {
    }

    record AshbyResponse(List<AshbyJob> jobs) {
    }

    record AshbyJob(String id, String title, String department, String team, String employmentType,
                    String location, Boolean isRemote, String workplaceType, Boolean isListed,
                    String jobUrl, String descriptionPlain, String publishedAt) {
    }
}
