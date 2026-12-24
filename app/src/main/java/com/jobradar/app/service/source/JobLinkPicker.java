package com.jobradar.app.service.source;

import java.util.List;

/**
 * Picks the job openings from a careers page's numbered links. Picks refer to links by number, so a job can only
 * come from a link that is really on the page.
 */
public interface JobLinkPicker {

    /** One job opening: the number of its link and what the page says about it. */
    record Pick(int link, String title, String location, boolean remote) {
    }

    /** Picking failed (e.g. the AI service was down); try again later rather than treating the page as empty. */
    class PickFailedException extends RuntimeException {
        public PickFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    boolean isEnabled();

    /**
     * @param pageUrl  the careers page's address, for context
     * @param linkList the page's links as numbered lines, from {@link PageJobExtractor.Parsed#linkList()}
     * @return the job openings, possibly none
     * @throws PickFailedException if no answer could be had
     */
    List<Pick> pick(String pageUrl, String linkList);
}
