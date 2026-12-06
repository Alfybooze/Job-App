package com.jobradar.app.service.source;

import com.jobradar.app.model.JobPosting;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Remote OK. API: https://remoteok.com/api
 * Their terms require linking back to the original Remote OK posting and naming them as the
 * source, which the dashboard does. The first array element is a legal notice, not a job.
 */
@Component
public class RemoteOkSource implements JobSource {

    private final RestClient http;

    public RemoteOkSource(RestClient jobSourceRestClient) {
        this.http = jobSourceRestClient;
    }

    @Override
    public String name() {
        return "remoteok";
    }

    @Override
    public boolean supportsKeywordSearch() {
        return false;
    }

    @Override
    public List<FetchedJob> fetch(String keyword) {
        Job[] jobs = http.get()
                .uri("https://remoteok.com/api")
                .retrieve()
                .body(Job[].class);
        if (jobs == null) {
            return List.of();
        }
        return Arrays.stream(jobs)
                .filter(j -> j.id() != null && j.position() != null && j.url() != null)
                .map(j -> new FetchedJob(
                        name(),
                        j.id(),
                        j.position(),
                        j.company(),
                        j.location(),
                        j.url(),
                        Text.htmlToPlain(j.description(), JobPosting.MAX_DESCRIPTION),
                        j.tags() == null ? List.of() : j.tags(),
                        true,
                        j.epoch() == null ? null : Instant.ofEpochSecond(j.epoch())))
                .toList();
    }

    record Job(
            String id,
            Long epoch,
            String company,
            String position,
            List<String> tags,
            String description,
            String location,
            String url) {
    }
}
