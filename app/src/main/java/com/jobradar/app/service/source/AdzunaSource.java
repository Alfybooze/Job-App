package com.jobradar.app.service.source;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jobradar.app.config.JobRadarProperties;
import com.jobradar.app.model.JobPosting;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Adzuna, a large aggregator that also covers on-site jobs in many countries.
 * Needs a free key from https://developer.adzuna.com/ (set ADZUNA_APP_ID / ADZUNA_APP_KEY).
 * Turned off when no key is configured.
 */
@Component
public class AdzunaSource implements JobSource {

    private final RestClient http;
    private final JobRadarProperties.Adzuna config;

    public AdzunaSource(RestClient jobSourceRestClient, JobRadarProperties properties) {
        this.http = jobSourceRestClient;
        this.config = properties.adzuna();
    }

    @Override
    public String name() {
        return "adzuna";
    }

    @Override
    public boolean supportsKeywordSearch() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return config.enabled();
    }

    /** Adzuna's free plan has a daily call limit, and this source makes one call per keyword. */
    @Override
    public java.time.Duration minInterval() {
        return java.time.Duration.ofHours(1);
    }

    @Override
    public List<FetchedJob> fetch(String keyword) {
        Response response = http.get()
                .uri("https://api.adzuna.com/v1/api/jobs/{country}/search/1"
                                + "?app_id={id}&app_key={key}&what={q}&results_per_page=50&sort_by=date",
                        config.country(), config.appId(), config.appKey(), keyword)
                .retrieve()
                .body(Response.class);
        if (response == null || response.results() == null) {
            return List.of();
        }
        return response.results().stream()
                .filter(j -> j.id() != null && j.redirectUrl() != null)
                .map(j -> {
                    String description = Text.htmlToPlain(j.description(), JobPosting.MAX_DESCRIPTION);
                    String location = j.location() == null ? null : j.location().displayName();
                    return new FetchedJob(
                            name(),
                            j.id(),
                            j.title(),
                            j.company() == null ? null : j.company().displayName(),
                            location,
                            j.redirectUrl(),
                            description,
                            List.of(),
                            isRemote(j.title(), location, description),
                            parseDate(j.created()));
                })
                .toList();
    }

    private static final Pattern REMOTE_WORD = Pattern.compile("\\bremote\\b");
    private static final Pattern CLEARLY_REMOTE = Pattern.compile(
            "\\b(fully|100%|completely) remote\\b|\\bremote[- ]first\\b|\\bwork from anywhere\\b");

    /**
     * Adzuna has no remote flag. Any mention of "remote" in the description isn't enough ("no remote work"),
     * so a job counts as remote only if its title or location says so, or its description clearly does.
     */
    static boolean isRemote(String title, String location, String description) {
        return REMOTE_WORD.matcher(lower(title)).find()
                || REMOTE_WORD.matcher(lower(location)).find()
                || CLEARLY_REMOTE.matcher(lower(description)).find();
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static Instant parseDate(String s) {
        try {
            return s == null ? null : Instant.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    record Response(List<Job> results) {
    }

    record Job(
            String id,
            String title,
            String description,
            @JsonProperty("redirect_url") String redirectUrl,
            String created,
            Named company,
            Named location) {
    }

    record Named(@JsonProperty("display_name") String displayName) {
    }
}
