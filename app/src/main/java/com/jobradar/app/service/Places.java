package com.jobradar.app.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Countries and regions, with their common aliases ("US", "USA", "United States" are one place), and
 * a reader that finds where a job description says a remote job is limited to ("must be based in the UK",
 * "US only", "authorized to work in Canada").
 * <p>
 * Only places in this list are recognised, so ordinary words never count as places. Cities and US states
 * aren't listed: a description that limits a job to one of those isn't caught here.
 */
final class Places {

    /** Each line: the place's name, then its aliases. Ambiguous names (Jordan, Chad, Georgia) are left out. */
    private static final List<String> GROUPS = List.of(
            // Regions
            "europe|eu|european union|eea|european economic area",
            "emea", "africa", "americas", "north america", "latin america|latam|south america",
            "asia", "apac|asia pacific|asia-pacific", "middle east|mena", "oceania",
            // Countries
            "united states|us|usa|u.s.|u.s.a.|united states of america",
            "united kingdom|uk|u.k.|great britain|britain|england|scotland|wales|northern ireland",
            "canada", "mexico", "brazil", "argentina", "chile", "colombia", "peru", "uruguay", "ecuador",
            "venezuela", "costa rica", "panama", "guatemala", "dominican republic", "puerto rico",
            "ireland", "france", "germany", "spain", "portugal", "italy", "netherlands|holland", "belgium",
            "luxembourg", "switzerland", "austria", "denmark", "sweden", "norway", "finland", "iceland",
            "poland", "czech republic|czechia", "slovakia", "hungary", "romania", "bulgaria", "greece",
            "croatia", "serbia", "slovenia", "bosnia", "albania", "north macedonia", "montenegro",
            "estonia", "latvia", "lithuania", "ukraine", "moldova", "belarus", "russia", "turkey|türkiye",
            "cyprus", "malta", "armenia", "azerbaijan",
            "nigeria", "ghana", "kenya", "south africa", "egypt", "morocco", "tunisia", "algeria",
            "ethiopia", "uganda", "tanzania", "rwanda", "senegal", "cameroon", "ivory coast|cote d'ivoire",
            "zambia", "zimbabwe", "botswana", "namibia", "mozambique", "angola", "malawi", "mauritius",
            "israel", "united arab emirates|uae|u.a.e.|dubai", "saudi arabia|ksa", "qatar", "kuwait",
            "bahrain", "oman", "lebanon", "iran", "iraq",
            "india", "pakistan", "bangladesh", "sri lanka", "nepal", "china", "hong kong", "taiwan",
            "japan", "south korea|korea", "singapore", "malaysia", "indonesia", "philippines", "thailand",
            "vietnam|viet nam", "cambodia", "kazakhstan", "uzbekistan",
            "australia", "new zealand");

    /** Alias (lower case) to the place's name. */
    private static final Map<String, String> NAME_OF = new HashMap<>();
    /** Place's name to all its aliases. */
    private static final Map<String, List<String>> ALIASES = new HashMap<>();

    /** Any known place. "US" must be in capitals, so the word "us" isn't read as the country. */
    private static final Pattern PLACE;

    static {
        for (String group : GROUPS) {
            List<String> aliases = List.of(group.split("\\|"));
            for (String alias : aliases) {
                NAME_OF.put(alias, aliases.get(0));
            }
            ALIASES.put(aliases.get(0), aliases);
        }
        String alternation = NAME_OF.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed())   // "united states of america" before "united states"
                .map(a -> a.equals("us") ? "(?-i:US)" : Pattern.quote(a))
                .collect(Collectors.joining("|"));
        PLACE = Pattern.compile("(?<![\\p{L}0-9])(?:" + alternation + ")(?![\\p{L}0-9])", Pattern.CASE_INSENSITIVE);
    }

    /** Phrases after which a description names where candidates must be. */
    private static final Pattern LIMIT_BEFORE = Pattern.compile(
            "\\b(?:"
                    + "(?:must|need to|needs to|should|required to|have to)\\s+(?:be\\s+)?(?:currently\\s+|physically\\s+)?"
                    + "(?:based|located|residing|reside|resident|live|living)\\s+(?:in|within|inside)"
                    + "|(?:authori[sz]ed|eligible|legally (?:able|allowed|entitled)|right)\\s+to\\s+work\\s+(?:in|within|for)"
                    + "|(?:open to|accepting applications from|hiring (?:in|from)|available to)\\s+"
                    + "(?:candidates|applicants|residents|people|talent|those)?\\s*(?:who are\\s+)?"
                    + "(?:based|located|residing|living)?\\s*(?:in|from|within)"
                    + "|(?:candidates|applicants)\\s+(?:must be\\s+|should be\\s+)?(?:based|located|residing)\\s+(?:in|within)"
                    + "|(?:residents|citizens) of"
                    + ")\\b",
            Pattern.CASE_INSENSITIVE);

    /** "This role is not open to candidates in the US": a phrase above that is negated doesn't limit anything. */
    private static final Pattern NEGATED = Pattern.compile("(?:\\b(?:not|never|except|excluding|outside)\\b|n't\\b)[^.;!?\\n]{0,25}$",
            Pattern.CASE_INSENSITIVE);

    /** "UK only", "US-based only", "EU residents only". */
    private static final Pattern LIMIT_AFTER = Pattern.compile(
            "^[\\s-]*(?:based\\s+)?(?:candidates\\s+|applicants\\s+|residents\\s+|citizens\\s+)?only\\b",
            Pattern.CASE_INSENSITIVE);

    private Places() {
    }

    /** All the ways of writing a place, e.g. "US" gives "united states", "us", "usa", ... A place not listed gives itself. */
    static List<String> aliasesOf(String place) {
        String key = place.trim().toLowerCase(Locale.ROOT);
        String name = NAME_OF.get(key);
        return name == null ? List.of(key) : ALIASES.get(name);
    }

    /** The places a job description limits a remote job to, by name ("united states"); empty if it doesn't. */
    static Set<String> limitsIn(String description) {
        if (description == null || description.isBlank()) {
            return Set.of();
        }
        String text = description.replaceAll("\\s+", " ");
        Set<String> found = new LinkedHashSet<>();

        // "must be based in the UK or Ireland": the places in the rest of that sentence.
        Matcher before = LIMIT_BEFORE.matcher(text);
        while (before.find()) {
            if (NEGATED.matcher(text.substring(Math.max(0, before.start() - 30), before.start())).find()) {
                continue;
            }
            String rest = text.substring(before.end(), Math.min(text.length(), before.end() + 100)).split("[.;!?:]")[0];
            Matcher place = PLACE.matcher(rest);
            while (place.find()) {
                found.add(nameOf(place.group()));
            }
        }

        // "US only", "UK-based candidates only".
        Matcher place = PLACE.matcher(text);
        while (place.find()) {
            String after = text.substring(place.end(), Math.min(text.length(), place.end() + 40));
            if (LIMIT_AFTER.matcher(after).find()) {
                found.add(nameOf(place.group()));
            }
        }
        return found;
    }

    /** True if one of the search's places is among these place names. */
    static boolean anyIn(List<String> places, Set<String> names) {
        return places.stream().map(Places::nameOf).anyMatch(names::contains);
    }

    private static String nameOf(String alias) {
        String key = alias.trim().toLowerCase(Locale.ROOT);
        return NAME_OF.getOrDefault(key, key);
    }
}
