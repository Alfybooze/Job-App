package com.jobradar.app.service.source;

import java.time.Instant;
import java.util.List;

/** A job as returned by a source, before it is stored. */
public record FetchedJob(
        String source,
        String externalId,
        String title,
        String company,
        String location,
        String url,
        String description,
        List<String> tags,
        boolean remote,
        Instant postedAt) {
}
