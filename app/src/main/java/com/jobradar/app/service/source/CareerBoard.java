package com.jobradar.app.service.source;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A company's public job board: one on a hosted platform we can read through its API (Greenhouse, Lever or Ashby),
 * or any other public careers page, read from the page itself ({@link Platform#PAGE}). Stored on a search as a
 * short "spec" such as {@code greenhouse:anthropic} or {@code page:42}, which is also the {@code source} of the
 * postings fetched from it. For a page, the slug is the id of its {@link com.jobradar.app.model.CareerPage} row,
 * which holds the address.
 */
public record CareerBoard(Platform platform, String slug) {

    /** Board slugs are short ids from the platform's URL. Keeps spec() within JobPosting.source's 50 chars. */
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9._-]{0,37}");

    public enum Platform {
        GREENHOUSE("Greenhouse"),
        LEVER("Lever"),
        ASHBY("Ashby"),
        /** A careers page on no known platform; its jobs are read from the page. */
        PAGE("Careers page");

        private final String label;

        Platform(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public CareerBoard {
        slug = slug.toLowerCase(Locale.ROOT);
        if (!SLUG.matcher(slug).matches()) {
            throw new IllegalArgumentException("Not a valid board id: " + slug);
        }
    }

    /** Builds a board if the slug is valid, else empty. */
    public static Optional<CareerBoard> of(Platform platform, String slug) {
        try {
            return Optional.of(new CareerBoard(platform, slug));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Parses a stored spec such as "lever:palantir". */
    public static Optional<CareerBoard> parse(String spec) {
        int colon = spec == null ? -1 : spec.indexOf(':');
        if (colon < 0) {
            return Optional.empty();
        }
        try {
            Platform platform = Platform.valueOf(spec.substring(0, colon).trim().toUpperCase(Locale.ROOT));
            return of(platform, spec.substring(colon + 1).trim());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public String spec() {
        return platform.name().toLowerCase(Locale.ROOT) + ":" + slug;
    }

    /** Whether this is a careers page rather than a board on a known platform. */
    public boolean isPage() {
        return platform == Platform.PAGE;
    }

    /**
     * The public page where people browse the board. Null for a careers page, whose address is stored in its
     * CareerPage row: use {@link com.jobradar.app.service.BoardLinks} to show any board.
     */
    public String pageUrl() {
        return switch (platform) {
            case GREENHOUSE -> "https://job-boards.greenhouse.io/" + slug;
            case LEVER -> "https://jobs.lever.co/" + slug;
            case ASHBY -> "https://jobs.ashbyhq.com/" + slug;
            case PAGE -> null;
        };
    }

    /** E.g. "anthropic (Greenhouse)". For a careers page, see {@link com.jobradar.app.service.BoardLinks}. */
    public String label() {
        return slug + " (" + platform.label() + ")";
    }
}
