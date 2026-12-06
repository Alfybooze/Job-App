package com.jobradar.app.service.source;

import java.util.regex.Pattern;

/** Helpers for cleaning up job descriptions, which most APIs return as HTML. */
public final class Text {

    private static final Pattern TAGS = Pattern.compile("<[^>]+>");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private Text() {
    }

    public static String htmlToPlain(String html, int maxLength) {
        if (html == null) {
            return "";
        }
        String text = TAGS.matcher(html).replaceAll(" ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
        text = SPACES.matcher(text).replaceAll(" ").trim();
        return truncate(text, maxLength);
    }

    /** Turns escaped HTML ("&amp;lt;p&amp;gt;") back into HTML ("&lt;p&gt;"). */
    public static String unescapeHtml(String s) {
        if (s == null) {
            return null;
        }
        return s.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&");
    }

    public static String truncate(String s, int maxLength) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLength ? s : s.substring(0, maxLength);
    }
}
