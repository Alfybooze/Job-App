package com.jobradar.app.service.source;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jobradar.app.model.JobPosting;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Arbeitnow (mostly Europe, many remote roles). Docs: https://www.arbeitnow.com/blog/job-board-api
 * The API has no keyword search; it returns the newest jobs, which we filter ourselves.
 */
@Component
public class ArbeitnowSource implements JobSource {

    private static final int PAGES = 3;

    private final RestClient http;

    public ArbeitnowSource(RestClient jobSourceRestClient) {
        this.http = jobSourceRestClient;
    }

    @Override
    public String name() {
        return "arbeitnow";
    }

    @Override
    public boolean supportsKeywordSearch() {
        return false;
    }

    @Override
    public List<FetchedJob> fetch(String keyword) {
        List<FetchedJob> result = new ArrayList<>();
        for (int page = 1; page <= PAGES; page++) {
            Response response = http.get()
                    .uri("https://www.arbeitnow.com/api/job-board-api?page={p}", page)
                    .retrieve()
                    .body(Response.class);
            if (response == null || response.data() == null || response.data().isEmpty()) {
                break;
            }
            for (Job j : response.data()) {
                if (j.slug() == null || j.url() == null) {
                    continue;
                }
                List<String> tags = new ArrayList<>();
                if (j.tags() != null) tags.addAll(j.tags());
                if (j.jobTypes() != null) tags.addAll(j.jobTypes());
                result.add(new FetchedJob(
                        name(),
                        j.slug(),
                        j.title(),
                        j.companyName(),
                        j.location(),
                        j.url(),
                        Text.htmlToPlain(j.description(), JobPosting.MAX_DESCRIPTION),
                        tags,
                        j.remote(),
                        j.createdAt() == null ? null : Instant.ofEpochSecond(j.createdAt())));
            }
        }
        return result;
    }

    record Response(List<Job> data) {
    }

    record Job(
            String slug,
            @JsonProperty("company_name") String companyName,
            String title,
            String description,
            boolean remote,
            String url,
            List<String> tags,
            @JsonProperty("job_types") List<String> jobTypes,
            String location,
            @JsonProperty("created_at") Long createdAt) {
    }
}
