package com.jobradar.app.service.source;

import java.time.Duration;
import java.util.List;

/**
 * A job board we can pull postings from. Add a new board by writing a {@code @Component}
 * that implements this interface; the scanner picks it up automatically.
 */
public interface JobSource {

    /** Short id stored on each posting, e.g. "remotive". */
    String name();

    /** True if the API can search by keyword; false if it only returns a feed of the latest jobs. */
    boolean supportsKeywordSearch();

    /**
     * Fetch postings.
     *
     * @param keyword one keyword to search for, or {@code null} when {@link #supportsKeywordSearch()} is false
     */
    List<FetchedJob> fetch(String keyword);

    /** Shortest gap between two calls with the same keyword, so we stay polite to the API. */
    default Duration minInterval() {
        return Duration.ofMinutes(25); // just under the 30-minute scan interval, so every scheduled scan fetches
    }

    default boolean isEnabled() {
        return true;
    }
}
