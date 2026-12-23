package com.jobradar.app.service;

import java.util.Optional;
import java.util.Set;

/**
 * Where in the world a user is, roughly, for the search form's "near you" suggestions. Worked out from the
 * browser's IANA time zone (e.g. "Africa/Lagos"), which needs no permission prompt and no IP lookup.
 */
public enum Region {
    AFRICA("Africa"),
    EUROPE("Europe"),
    MIDDLE_EAST("Middle East"),
    ASIA("Asia"),
    NORTH_AMERICA("North America"),
    LATIN_AMERICA("Latin America"),
    OCEANIA("Oceania");

    private final String label;

    Region(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** "Asia/..." zones that are in the Middle East. */
    private static final Set<String> MIDDLE_EAST_CITIES = Set.of(
            "Dubai", "Riyadh", "Qatar", "Bahrain", "Kuwait", "Muscat", "Aden", "Baghdad", "Tehran", "Jerusalem",
            "Tel_Aviv", "Amman", "Beirut", "Damascus", "Gaza", "Hebron", "Nicosia", "Famagusta");

    /** "America/..." zones in the US and Canada; the rest of "America/" is Latin America and the Caribbean. */
    private static final Set<String> NORTH_AMERICA_CITIES = Set.of(
            "New_York", "Chicago", "Denver", "Los_Angeles", "Phoenix", "Anchorage", "Juneau", "Sitka", "Metlakatla",
            "Yakutat", "Nome", "Adak", "Boise", "Detroit", "Menominee", "Indianapolis", "Fort_Wayne", "Louisville",
            "Shiprock", "Toronto", "Montreal", "Vancouver", "Edmonton", "Winnipeg", "Regina", "Swift_Current",
            "Halifax", "Glace_Bay", "Moncton", "Goose_Bay", "St_Johns", "Whitehorse", "Dawson", "Dawson_Creek",
            "Fort_Nelson", "Creston", "Inuvik", "Yellowknife", "Iqaluit", "Rankin_Inlet", "Resolute", "Cambridge_Bay",
            "Thunder_Bay", "Nipigon", "Rainy_River", "Atikokan", "Pangnirtung", "Coral_Harbour");

    /** The region of an IANA time zone id such as "Europe/Berlin", or empty for "UTC", blanks and the unknown. */
    public static Optional<Region> fromTimeZone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return Optional.empty();
        }
        String tz = timeZone.strip();
        int slash = tz.indexOf('/');
        String area = slash < 0 ? tz : tz.substring(0, slash);
        String place = slash < 0 ? "" : tz.substring(slash + 1);
        Region region = switch (area) {
            case "Africa" -> AFRICA;
            case "Europe", "Arctic" -> EUROPE;
            case "Asia" -> MIDDLE_EAST_CITIES.contains(place) ? MIDDLE_EAST : ASIA;
            case "Australia" -> OCEANIA;
            case "US", "Canada" -> NORTH_AMERICA;
            case "America" -> place.startsWith("Indiana/") || place.startsWith("Kentucky/")
                    || place.startsWith("North_Dakota/") || NORTH_AMERICA_CITIES.contains(place)
                    ? NORTH_AMERICA : LATIN_AMERICA;
            case "Pacific" -> switch (place) {
                case "Honolulu", "Johnston" -> NORTH_AMERICA;
                case "Galapagos", "Easter" -> LATIN_AMERICA;
                default -> OCEANIA;
            };
            case "Atlantic" -> switch (place) {
                case "Cape_Verde", "St_Helena" -> AFRICA;
                case "Bermuda" -> NORTH_AMERICA;
                case "Stanley", "South_Georgia" -> LATIN_AMERICA;
                default -> EUROPE;   // Canary, Madeira, Azores, Reykjavik, Faroe
            };
            case "Indian" -> switch (place) {
                case "Maldives", "Chagos", "Christmas", "Cocos" -> ASIA;
                default -> AFRICA;   // Mauritius, Reunion, Mayotte, Comoro, Antananarivo, Mahe
            };
            default -> switch (tz) {   // old-style ids that browsers sometimes still report
                case "Israel" -> MIDDLE_EAST;
                case "Iran" -> MIDDLE_EAST;
                case "Japan", "Singapore", "Hongkong", "PRC", "ROK", "ROC" -> ASIA;
                case "Egypt", "Libya" -> AFRICA;
                case "NZ" -> OCEANIA;
                default -> null;
            };
        };
        return Optional.ofNullable(region);
    }
}
