package com.jobradar.app.service.source;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Downloads web pages that users link to. The address comes from a user, so every redirect hop is checked and the
 * server can't be pointed at itself or the private network.
 */
@Slf4j
@Component
public class PageDownloader {

    /** Sent with every request, and the name a site's robots.txt can address. */
    static final String USER_AGENT = "Mozilla/5.0 (compatible; JobRadar/0.1; job alert bot)";

    private static final int MAX_PAGE_BYTES = 3 * 1024 * 1024;
    private static final int MAX_ROBOTS_BYTES = 256 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER) // followed by hand so every hop is checked
            .build();

    /** The page's HTML, or empty if it isn't a public page that answered 200. */
    public Optional<String> download(URI uri) {
        try {
            Response page = get(uri, "text/html,application/xhtml+xml", MAX_PAGE_BYTES);
            if (page.body().isEmpty() && page.temporary()) {
                // Sites behind bot protection sometimes refuse one request and allow the next.
                Thread.sleep(RETRY_DELAY);
                page = get(uri, "text/html,application/xhtml+xml", MAX_PAGE_BYTES);
            }
            return page.body();
        } catch (IOException e) {
            log.debug("Could not read {}: {}", uri, e.getMessage());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    /**
     * Whether the site's robots.txt lets bots like JobRadar read this page. No robots.txt, or one that can't be
     * read, means yes.
     */
    public boolean allowedByRobots(URI uri) {
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        return robotsTxt(uri).map(txt -> robotsAllow(txt, path)).orElse(true);
    }

    /** Each site's robots.txt, kept for an hour, since reading a page's jobs may open many pages on one site. */
    private final Map<String, CachedRobots> robotsCache = new ConcurrentHashMap<>();

    private record CachedRobots(Optional<String> text, Instant fetchedAt) {
    }

    private static final Duration ROBOTS_TTL = Duration.ofHours(1);

    private Optional<String> robotsTxt(URI uri) {
        String origin = (uri.getScheme() + "://" + uri.getRawAuthority()).toLowerCase(Locale.ROOT);
        CachedRobots cached = robotsCache.get(origin);
        if (cached != null && cached.fetchedAt().plus(ROBOTS_TTL).isAfter(Instant.now())) {
            return cached.text();
        }
        Optional<String> text;
        try {
            text = get(URI.create(origin + "/robots.txt"), "text/plain", MAX_ROBOTS_BYTES).body();
        } catch (IOException | IllegalArgumentException e) {
            text = Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
        if (robotsCache.size() > 1000) {
            robotsCache.clear();
        }
        robotsCache.put(origin, new CachedRobots(text, Instant.now()));
        return text;
    }

    /**
     * Reads robots.txt rules for "*" and for "JobRadar". The longest matching Allow or Disallow wins, as Google
     * reads them; a group for JobRadar replaces the "*" group.
     */
    static boolean robotsAllow(String robotsTxt, String path) {
        List<String[]> starRules = new ArrayList<>();
        List<String[]> ownRules = new ArrayList<>();
        List<String> agents = new ArrayList<>();
        boolean inRules = false;
        for (String raw : robotsTxt.split("\\R")) {
            String line = raw.replaceFirst("#.*", "").strip();
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).strip();
            if (key.equals("user-agent")) {
                if (inRules) {
                    agents.clear();
                    inRules = false;
                }
                agents.add(value.toLowerCase(Locale.ROOT));
            } else if (key.equals("allow") || key.equals("disallow")) {
                inRules = true;
                for (String agent : agents) {
                    if (agent.equals("*")) {
                        starRules.add(new String[]{key, value});
                    } else if (agent.contains("jobradar")) {
                        ownRules.add(new String[]{key, value});
                    }
                }
            }
        }
        List<String[]> rules = ownRules.isEmpty() ? starRules : ownRules;
        int bestLength = -1;
        boolean allowed = true;
        for (String[] rule : rules) {
            String pattern = rule[1];
            if (pattern.isEmpty() || !matchesRobotsPattern(pattern, path)) {
                continue;   // "Disallow:" with nothing means allow everything
            }
            boolean allow = rule[0].equals("allow");
            if (pattern.length() > bestLength) {
                bestLength = pattern.length();
                allowed = allow;
            } else if (pattern.length() == bestLength && allow) {
                allowed = true;   // on a tie, Allow wins
            }
        }
        return allowed;
    }

    /** robots.txt paths are prefixes, with "*" for any characters and a trailing "$" for the end. */
    private static boolean matchesRobotsPattern(String pattern, String path) {
        boolean anchored = pattern.endsWith("$");
        String p = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;
        StringBuilder regex = new StringBuilder();
        for (String part : p.split("\\*", -1)) {
            if (!regex.isEmpty()) {
                regex.append(".*");
            }
            regex.append(java.util.regex.Pattern.quote(part));
        }
        return path.matches(regex + (anchored ? "" : ".*"));
    }

    /** A page's body (if it answered 200), and whether a refusal looked temporary (403, 429 or 503). */
    private record Response(Optional<String> body, boolean temporary) {
        static final Response NONE = new Response(Optional.empty(), false);
    }

    private static final Duration RETRY_DELAY = Duration.ofMillis(1500);

    private Response get(URI uri, String accept, int maxBytes) throws IOException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isPublicWebAddress(current)) {
                return Response.NONE;
            }
            HttpRequest request = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", accept)
                    .GET()
                    .build();
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            log.debug("GET {} -> {}", current, status);
            if (status >= 300 && status < 400) {
                // Read the (short) redirect body before moving on: closing it unread resets the HTTP/2 stream,
                // which made the next hop fail on some sites (www.paystack.com -> paystack.com).
                try (InputStream body = response.body()) {
                    body.readNBytes(64 * 1024);
                }
                Optional<String> location = response.headers().firstValue("location");
                if (location.isEmpty()) {
                    return Response.NONE;
                }
                current = current.resolve(location.get());
                continue;
            }
            try (InputStream body = response.body()) {
                if (status != 200) {
                    return new Response(Optional.empty(), status == 403 || status == 429 || status == 503);
                }
                return new Response(Optional.of(new String(body.readNBytes(maxBytes), StandardCharsets.UTF_8)), false);
            }
        }
        return Response.NONE;
    }

    static boolean isPublicWebAddress(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            return false;
        }
        if (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
            return addresses.length > 0 && Arrays.stream(addresses).allMatch(PageDownloader::isPublicAddress);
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
}
