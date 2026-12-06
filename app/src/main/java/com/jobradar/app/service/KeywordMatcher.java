package com.jobradar.app.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.service.source.CareerBoard;

/**
 * Decides whether a posting fits a saved search.
 * Keywords match as whole words, so "java" does not match "javascript", and "spring boot"
 * matches "Spring-Boot". A keyword in the title scores 3 points, one only in the description scores 1.
 */
@Component
public class KeywordMatcher {

    private static final int TITLE_WEIGHT = 3;
    private static final int BODY_WEIGHT = 1;

    private final Map<String, Pattern> patterns = new ConcurrentHashMap<>();

    public record Result(boolean matches, int score, List<String> matchedKeywords) {
        static final Result NO_MATCH = new Result(false, 0, List.of());
    }

    public Result evaluate(JobSearch search, JobPosting posting) {
        if (!sourceOk(search, posting)) {
            return Result.NO_MATCH;
        }
        if (search.isRemoteOnly() && !posting.isRemote()) {
            return Result.NO_MATCH;
        }
        if (!locationOk(search, posting)) {
            return Result.NO_MATCH;
        }

        String title = normalize(posting.getTitle());
        String body = normalize(posting.getDescription() + " " + posting.getTags());

        for (String excluded : search.excludeList()) {
            if (contains(title, excluded) || contains(body, excluded)) {
                return Result.NO_MATCH;
            }
        }

        List<String> keywords = search.keywordList();
        List<String> matched = new ArrayList<>();
        int score = 0;
        for (String keyword : keywords) {
            if (contains(title, keyword)) {
                score += TITLE_WEIGHT;
                matched.add(keyword);
            } else if (contains(body, keyword)) {
                score += BODY_WEIGHT;
                matched.add(keyword);
            }
        }

        boolean matches = switch (search.getMatchMode()) {
            case ANY -> !matched.isEmpty();
            case ALL -> !keywords.isEmpty() && matched.size() == keywords.size();
        };
        return matches ? new Result(true, score, matched) : Result.NO_MATCH;
    }

    /** A search with job sites only matches postings from those sites; one without matches the general boards. */
    private static boolean sourceOk(JobSearch search, JobPosting posting) {
        List<CareerBoard> boards = search.boardList();
        if (boards.isEmpty()) {
            return CareerBoard.parse(posting.getSource()).isEmpty();
        }
        return boards.stream().anyMatch(b -> b.spec().equals(posting.getSource()));
    }

    /**
     * With no location on the search, any place is fine. Otherwise:
     * <ul>
     *   <li>a job whose location names one of the search's places matches, on-site or remote;</li>
     *   <li>any other on-site job doesn't;</li>
     *   <li>any other remote job matches only if it's open everywhere ("Remote", "Worldwide", no location).
     *       "Remote - US" or "Europe only" is open only there, so it doesn't.</li>
     * </ul>
     * Places match as whole words: "Lagos" matches "Lagos, Nigeria" but "UK" doesn't match "Ukraine".
     */
    private boolean locationOk(JobSearch search, JobPosting posting) {
        List<String> wanted = search.locationList();
        if (wanted.isEmpty()) {
            return true;
        }
        String where = normalize(posting.getLocation());
        if (wanted.stream().anyMatch(place -> contains(where, place))) {
            return true;
        }
        return posting.isRemote() && openEverywhere(where);
    }

    /** Words that say how or whether a job is remote, rather than where. */
    private static final Pattern NOT_A_PLACE = Pattern.compile(
            "\\b(remote|remotely|fully|only|work|from|home|wfh|first|friendly|based|distributed|flexible"
                    + "|worldwide|anywhere|global|globally|international|team|location|locations|or|and|in|the|of)\\b");

    /**
     * True if a remote job's location text doesn't restrict it to any place: once the words above are
     * removed, nothing is left. "Remote", "Worldwide" and "" are open to everyone. "Anywhere in the US"
     * leaves "us", so it is only open in the US: it matches a search whose locations include "US"
     * (checked before this, in locationOk) and no other.
     */
    private static boolean openEverywhere(String normalizedLocation) {
        String places = NOT_A_PLACE.matcher(normalizedLocation.replaceAll("[^a-z]+", " ")).replaceAll(" ");
        return places.isBlank();
    }

    private boolean contains(String normalizedText, String keyword) {
        Pattern p = patterns.computeIfAbsent(normalize(keyword),
                k -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(k) + "(?![a-z0-9])"));
        return p.matcher(normalizedText).find();
    }

    /** Lower-case and treat "-", "_" and "/" as spaces, so "spring-boot" equals "spring boot". */
    private static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.ROOT).replaceAll("[-_/]", " ").replaceAll("\\s+", " ");
    }
}
