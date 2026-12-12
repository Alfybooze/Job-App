package com.jobradar.app.model;

import com.jobradar.app.service.source.CareerBoard;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * A saved search: "find me jobs matching these keywords". The scanner checks every
 * active search against newly fetched postings.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class JobSearch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private AppUser user;

    /** Comma-separated, e.g. "backend, python, java, spring boot, django". */
    @Column(nullable = false, length = 500)
    private String keywords;

    /** Comma-separated words that disqualify a posting, e.g. "php, pascal, C". */
    @Column(length = 500)
    private String excludeKeywords;

    /**
     * Optional comma-separated places, e.g. "Lagos, Nigeria, Africa". Jobs must be in one of them, on-site or
     * remote ("Remote, Nigeria"), unless includeRemote lets in remote jobs open to any location (see KeywordMatcher).
     */
    private String location;

    /**
     * Also match remote jobs with no location restriction ("Remote", "Worldwide"). Stored in the column
     * the old "remote only" setting used; a search that had it on now includes those jobs.
     */
    @Column(name = "remote_only")
    private boolean includeRemote;

    /**
     * Company job boards to search, as comma-separated specs such as "greenhouse:anthropic, lever:palantir".
     * Empty means the general job boards (Remotive, Arbeitnow, ...). Each one was checked when the search was saved.
     */
    @Column(length = 1000)
    private String sites;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatchMode matchMode = MatchMode.ANY;

    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public List<String> keywordList() {
        return split(keywords);
    }

    public List<String> excludeList() {
        return split(excludeKeywords);
    }

    public List<String> locationList() {
        return split(location);
    }

    /** The company job boards this search is limited to; empty means the general job boards. */
    public List<CareerBoard> boardList() {
        return split(sites).stream().map(CareerBoard::parse).flatMap(Optional::stream).toList();
    }

    /** A LinkedIn search URL for the same keywords. LinkedIn has no public API, so we link to it instead of scraping it. */
    public String linkedInSearchUrl() {
        String url = "https://www.linkedin.com/jobs/search/?f_TPR=r86400&keywords="
                + URLEncoder.encode(String.join(" ", keywordList()), StandardCharsets.UTF_8);
        if (!locationList().isEmpty()) {
            // LinkedIn takes a single place; the first one the user listed.
            url += "&location=" + URLEncoder.encode(locationList().get(0), StandardCharsets.UTF_8);
        }
        if (includeRemote && locationList().isEmpty()) {
            url += "&f_WT=2";   // remote jobs only; with a place, LinkedIn can't also add remote jobs elsewhere
        }
        return url;
    }

    private static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toLowerCase)
                .distinct()
                .toList();
    }

    public enum MatchMode {
        /** At least one keyword must appear. Results are ranked by how many match. */
        ANY,
        /** Every keyword must appear. */
        ALL
    }
}
