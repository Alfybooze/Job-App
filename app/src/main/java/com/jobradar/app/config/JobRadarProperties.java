package com.jobradar.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Settings under the "jobradar.*" prefix in application.properties. */
@ConfigurationProperties("jobradar")
public record JobRadarProperties(
        /* How far back to look for existing postings when a new search is created. */
        @DefaultValue("P14D") Duration matchLookback,
        @DefaultValue Adzuna adzuna,
        @DefaultValue Mail mail,
        @DefaultValue Ai ai) {

    /**
     * An AI model on Groq reviews each match against the user's profile. On only when GROQ_API_KEY is set.
     *
     * @param model            Groq model id
     * @param maxReviewsPerRun cap on matches reviewed per scan, to keep API costs predictable
     */
    public record Ai(@DefaultValue("openai/gpt-oss-120b") String model,
                     @DefaultValue("50") int maxReviewsPerRun) {
    }

    public record Adzuna(String appId, String appKey, @DefaultValue("gb") String country) {
        public boolean enabled() {
            return appId != null && !appId.isBlank() && appKey != null && !appKey.isBlank();
        }
    }

    public record Mail(@DefaultValue("jobradar@localhost") String from) {
    }
}
