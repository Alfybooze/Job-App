package com.jobradar.app.service;

import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.CareerPageReader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;

/**
 * How to show any board to the user: its address and a short name. A board on a known platform knows both itself;
 * a careers page's address is stored in its CareerPage row.
 */
@Component
@RequiredArgsConstructor
public class BoardLinks {

    private static final int MAX_LABEL = 48;

    private final CareerPageReader pages;

    /** Where people browse the board, or null if a careers page has been removed. */
    public String url(CareerBoard board) {
        return board.isPage() ? pages.urlOf(board).orElse(null) : board.pageUrl();
    }

    /** E.g. "anthropic (Greenhouse)", or "careers.acme.com/jobs" for a careers page. */
    public String label(CareerBoard board) {
        if (!board.isPage()) {
            return board.label();
        }
        String url = url(board);
        return url == null ? "careers page" : shortAddress(url);
    }

    /** "https://www.acme.com/careers/" becomes "acme.com/careers". */
    static String shortAddress(String url) {
        try {
            URI u = URI.create(url);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
            String path = u.getPath() == null ? "" : u.getPath().replaceAll("/+$", "");
            String s = host + path;
            return s.length() <= MAX_LABEL ? s : s.substring(0, MAX_LABEL - 1) + "…";
        } catch (IllegalArgumentException e) {
            return url;
        }
    }
}
