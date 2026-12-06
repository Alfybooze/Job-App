package com.jobradar.app.service.source;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A company's public job board on one of the hosted platforms we can read: Greenhouse, Lever or Ashby.
 * Stored on a search as a short "spec" such as {@code greenhouse:anthropic}, which is also the
 * {@code source} of the postings fetched from it.
 */
public record CareerBoard(Platform platform, String slug) {

    /** Board slugs are short ids from the platform's URL. Keeps spec() within JobPosting.source's 50 chars. */
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9._-]{0,37}");

    public enum Platform {
        GREENHOUSE("Greenhouse"),
        LEVER("Lever"),
        ASHBY("Ashby");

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

    /** The public page where people browse the board. */
    public String pageUrl() {
        return switch (platform) {
            case GREENHOUSE -> "https://job-boards.greenhouse.io/" + slug;
            case LEVER -> "https://jobs.lever.co/" + slug;
            case ASHBY -> "https://jobs.ashbyhq.com/" + slug;
        };
    }

    /** E.g. "anthropic (Greenhouse)". */
    public String label() {
        return slug + " (" + platform.label() + ")";
    }
}
