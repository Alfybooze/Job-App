package com.jobradar.app.service.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobradar.app.model.JobPosting;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads a careers page's HTML: the jobs it describes in schema.org JobPosting data (which many careers pages
 * include for Google's job search), and otherwise a numbered list of its links, for {@link JobLinkPicker} to pick
 * the job openings from. No network access, so it's easy to test.
 */
public final class PageJobExtractor {

    /** A job found on a careers page. {@code postedAt} is ISO-8601 or null; kept as text so it stores as plain JSON. */
    public record PageJob(String title, String url, String company, String location, boolean remote,
                          String description, String postedAt) {
    }

    /** One link on the page, numbered for the picker: the text around it and where it goes. */
    public record PageLink(int number, String text, String url) {
    }

    /**
     * What a page offers.
     *
     * @param siteName    the company's name if the page says it, else a name made from the address
     * @param structured  jobs from schema.org JobPosting data; empty if there is none
     * @param links       the page's links, for the picker when there's no structured data
     * @param fingerprint changes when the jobs or links on the page change, and not otherwise
     */
    public record Parsed(String siteName, List<PageJob> structured, List<PageLink> links, String fingerprint) {

        /** The links as numbered lines, the way the picker reads them. */
        public String linkList() {
            StringBuilder sb = new StringBuilder();
            for (PageLink l : links) {
                sb.append(l.number()).append(". ").append(l.text()).append(" -> ").append(l.url()).append('\n');
            }
            return sb.toString();
        }
    }

    /** At most this many links are listed, and this many characters in all, to keep the AI request small. */
    static final int MAX_LINKS = 250;
    static final int MAX_LIST_CHARS = 24_000;
    private static final int MAX_LINK_TEXT = 200;

    /** Links to these sites are never job openings on the company's page. */
    private static final Set<String> SOCIAL_HOSTS = Set.of("facebook.com", "twitter.com", "x.com", "instagram.com",
            "youtube.com", "tiktok.com", "linkedin.com", "glassdoor.com", "medium.com", "github.com", "apple.com",
            "play.google.com", "wa.me", "t.me");

    private static final ObjectMapper JSON = new ObjectMapper();

    private PageJobExtractor() {
    }

    public static Parsed parse(String html, URI page) {
        Document doc = Jsoup.parse(html, page.toString());
        String siteName = siteName(doc, page);
        List<PageJob> structured = structuredJobs(doc, page, siteName);

        // Scripts, styles and site-wide navigation are noise when looking for jobs.
        doc.select("script, style, noscript, svg, iframe, template, nav, body > header, body > footer").remove();
        List<PageLink> links = links(doc, page);

        StringBuilder print = new StringBuilder();
        structured.forEach(j -> print.append(j.title()).append('|').append(j.url()).append('|').append(j.location()).append('\n'));
        links.forEach(l -> print.append(l.text()).append('|').append(l.url()).append('\n'));
        return new Parsed(siteName, structured, links, sha256(print.toString()));
    }

    /**
     * The description on a single job's own page: from its JobPosting data if it has some, else the page's main
     * text. Empty if there's nothing useful.
     */
    public static String jobDescription(String html, URI jobPage) {
        Document doc = Jsoup.parse(html, jobPage.toString());
        for (PageJob job : structuredJobs(doc, jobPage, "")) {
            if (job.description() != null && !job.description().isBlank()) {
                return job.description();
            }
        }
        doc.select("script, style, noscript, svg, iframe, template, nav, header, footer, form, button").remove();
        Element main = doc.selectFirst("main, article, [role=main]");
        Element root = main != null ? main : doc.body();
        return Text.truncate(root == null ? "" : clean(root.text()), JobPosting.MAX_DESCRIPTION);
    }

    // --- schema.org JobPosting ---

    static List<PageJob> structuredJobs(Document doc, URI page, String siteName) {
        Map<String, PageJob> byUrl = new LinkedHashMap<>();
        for (Element script : doc.select("script[type=application/ld+json]")) {
            JsonNode root;
            try {
                root = JSON.readTree(script.data());
            } catch (Exception e) {
                continue;   // broken JSON-LD is common; skip it
            }
            collectJobPostings(root, page, siteName, byUrl);
        }
        return List.copyOf(byUrl.values());
    }

    private static void collectJobPostings(JsonNode node, URI page, String siteName, Map<String, PageJob> out) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(n -> collectJobPostings(n, page, siteName, out));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        if (isType(node, "JobPosting")) {
            PageJob job = toPageJob(node, page, siteName);
            if (job != null) {
                out.putIfAbsent(job.url(), job);
            }
            return;
        }
        // Lists of jobs come as an @graph, an ItemList, or ListItems wrapping the job.
        collectJobPostings(node.get("@graph"), page, siteName, out);
        collectJobPostings(node.get("itemListElement"), page, siteName, out);
        collectJobPostings(node.get("item"), page, siteName, out);
    }

    private static boolean isType(JsonNode node, String type) {
        JsonNode t = node.get("@type");
        if (t == null) {
            return false;
        }
        if (t.isArray()) {
            for (JsonNode each : t) {
                if (type.equalsIgnoreCase(each.asText())) {
                    return true;
                }
            }
            return false;
        }
        return type.equalsIgnoreCase(t.asText());
    }

    private static PageJob toPageJob(JsonNode job, URI page, String siteName) {
        String title = clean(text(job, "title"));
        if (title.isEmpty()) {
            return null;
        }
        String url = absolute(page, text(job, "url"));
        if (url == null) {
            url = withoutFragment(page);   // a job's own page often has no url of its own
        }
        String company = clean(text(job.path("hiringOrganization"), "name"));
        List<String> places = new ArrayList<>();
        JsonNode locations = job.get("jobLocation");
        if (locations != null) {
            List<JsonNode> each = new ArrayList<>();
            if (locations.isArray()) {
                locations.forEach(each::add);
            } else {
                each.add(locations);
            }
            for (JsonNode loc : each) {
                String place = address(loc.get("address"));
                if (!place.isEmpty() && !places.contains(place)) {
                    places.add(place);
                }
            }
        }
        boolean remote = text(job, "jobLocationType").toUpperCase(Locale.ROOT).contains("TELECOMMUTE");
        String location = String.join("; ", places);
        if (remote || location.toLowerCase(Locale.ROOT).contains("remote")) {
            remote = true;
            if (location.isEmpty()) {
                location = "Remote";
            }
        }
        String description = Text.htmlToPlain(Text.unescapeHtml(text(job, "description")), JobPosting.MAX_DESCRIPTION);
        return new PageJob(Text.truncate(title, 500), url, company.isEmpty() ? siteName : company,
                location.isEmpty() ? null : location, remote, description, isoDate(text(job, "datePosted")));
    }

    private static String address(JsonNode address) {
        if (address == null || address.isNull()) {
            return "";
        }
        if (address.isTextual()) {
            return clean(address.asText());
        }
        Set<String> parts = new LinkedHashSet<>();
        for (String field : List.of("addressLocality", "addressRegion", "addressCountry")) {
            JsonNode v = address.get(field);
            String s = v == null ? "" : clean(v.isObject() ? v.path("name").asText("") : v.asText(""));
            if (!s.isEmpty()) {
                parts.add(s);
            }
        }
        return String.join(", ", parts);
    }

    private static String isoDate(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(s.strip()).toInstant().toString();
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(s.strip().substring(0, Math.min(10, s.strip().length())))
                        .atStartOfDay().toInstant(ZoneOffset.UTC).toString();
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? "" : v.isValueNode() ? v.asText("") : "";
    }

    // --- Links ---

    static List<PageLink> links(Document doc, URI page) {
        String self = withoutFragment(page);
        Map<String, PageLink> byUrl = new LinkedHashMap<>();
        int chars = 0;
        for (Element a : doc.select("a[href]")) {
            String url = absolute(page, a.attr("href"));
            if (url == null || url.equals(self) || byUrl.containsKey(url) || isSocial(url)) {
                continue;
            }
            String text = Text.truncate(context(a), MAX_LINK_TEXT);
            if (text.isEmpty()) {
                continue;
            }
            String shown = sameHost(url, page) ? pathOf(url) : url;
            PageLink link = new PageLink(byUrl.size() + 1, text, shown);
            chars += text.length() + shown.length() + 8;
            if (byUrl.size() >= MAX_LINKS || chars > MAX_LIST_CHARS) {
                break;
            }
            byUrl.put(url, link);
        }
        // Keep the full address for each link; the picker sees the shorter one.
        List<PageLink> result = new ArrayList<>();
        byUrl.forEach((url, l) -> result.add(new PageLink(l.number(), l.text(), url)));
        return result;
    }

    /**
     * The link's text with what's around it, e.g. a job card's title, team and location, without growing into a
     * whole section of the page.
     */
    private static String context(Element a) {
        Element best = a;
        for (Element parent = a.parent(); parent != null && !parent.tagName().equals("body"); parent = parent.parent()) {
            if (parent.text().length() > MAX_LINK_TEXT || parent.select("a[href]").size() > 1) {
                break;
            }
            best = parent;
        }
        String text = clean(best.text());
        return text.isEmpty() ? clean(a.attr("title")) : text;
    }

    private static boolean isSocial(String url) {
        String host = hostOf(url);
        for (String social : SOCIAL_HOSTS) {
            if (host.equals(social) || host.endsWith("." + social)) {
                return true;
            }
        }
        return false;
    }

    // --- Helpers ---

    /** The company's name from the page's metadata, else from its address: "careers.acme.com" gives "Acme". */
    static String siteName(Document doc, URI page) {
        String og = clean(doc.select("meta[property=og:site_name]").attr("content"));
        if (!og.isEmpty()) {
            return Text.truncate(og, 255);
        }
        String host = page.getHost() == null ? "" : page.getHost().toLowerCase(Locale.ROOT);
        String[] parts = host.replaceFirst("^(www|careers|jobs|join|work)\\.", "").split("\\.");
        String name = parts.length == 0 ? host : parts[0];
        return name.isEmpty() ? host : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** An http(s) address for a link on the page, without its #fragment, or null for anything else. */
    static String absolute(URI page, String href) {
        if (href == null || href.isBlank()) {
            return null;
        }
        try {
            URI u = page.resolve(href.strip().replace(" ", "%20"));
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") || u.getHost() == null) {
                return null;
            }
            return withoutFragment(u);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String withoutFragment(URI u) {
        String s = u.toString();
        int hash = s.indexOf('#');
        return hash < 0 ? s : s.substring(0, hash);
    }

    private static boolean sameHost(String url, URI page) {
        return page.getHost() != null && hostOf(url).equals(hostOf(page.toString()));
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String pathOf(String url) {
        try {
            URI u = URI.create(url);
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            return u.getRawQuery() == null ? path : path + "?" + u.getRawQuery();
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
