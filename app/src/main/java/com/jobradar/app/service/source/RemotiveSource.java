package com.jobradar.app.service.source;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jobradar.app.model.JobPosting;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Remotive (remote jobs). Docs: https://remotive.com/api-documentation
 * They ask clients to call the API only a few times a day, so the interval is long.
 */
@Component
public class RemotiveSource implements JobSource {

    private final RestClient http;

    public RemotiveSource(RestClient jobSourceRestClient) {
        this.http = jobSourceRestClient;
    }

    @Override
    public String name() {
        return "remotive";
    }

    @Override
    public boolean supportsKeywordSearch() {
        return true;
    }

    @Override
    public Duration minInterval() {
        return Duration.ofHours(6);
    }

    @Override
    public List<FetchedJob> fetch(String keyword) {
        Response response = http.get()
                .uri("https://remotive.com/api/remote-jobs?limit=100&search={q}", keyword)
                .retrieve()
                .body(Response.class);
        if (response == null || response.jobs() == null) {
            return List.of();
        }
        return response.jobs().stream()
                .filter(j -> j.id() != null && j.url() != null)
                .map(j -> new FetchedJob(
                        name(),
                        j.id(),
                        j.title(),
                        j.companyName(),
                        j.candidateRequiredLocation(),
                        j.url(),
                        Text.htmlToPlain(j.description(), JobPosting.MAX_DESCRIPTION),
                        j.tags() == null ? List.of() : j.tags(),
                        true,
                        parseDate(j.publicationDate())))
                .toList();
    }

    private static Instant parseDate(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    record Response(List<Job> jobs) {
    }

    record Job(
            String id,
            String url,
            String title,
            @JsonProperty("company_name") String companyName,
            List<String> tags,
            @JsonProperty("publication_date") String publicationDate,
            @JsonProperty("candidate_required_location") String candidateRequiredLocation,
            String description) {
    }
}
