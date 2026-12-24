package com.jobradar.app.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RegionTest {

    @ParameterizedTest
    @CsvSource({
            "Africa/Lagos, AFRICA", "Africa/Nairobi, AFRICA", "Africa/Cairo, AFRICA", "Indian/Mauritius, AFRICA",
            "Europe/London, EUROPE", "Europe/Berlin, EUROPE", "Atlantic/Canary, EUROPE", "Europe/Istanbul, EUROPE",
            "Asia/Dubai, MIDDLE_EAST", "Asia/Riyadh, MIDDLE_EAST", "Asia/Jerusalem, MIDDLE_EAST",
            "Asia/Kolkata, ASIA", "Asia/Singapore, ASIA", "Asia/Tokyo, ASIA", "Indian/Maldives, ASIA",
            "America/New_York, NORTH_AMERICA", "America/Los_Angeles, NORTH_AMERICA", "America/Toronto, NORTH_AMERICA",
            "America/Indiana/Indianapolis, NORTH_AMERICA", "Pacific/Honolulu, NORTH_AMERICA",
            "America/Sao_Paulo, LATIN_AMERICA", "America/Mexico_City, LATIN_AMERICA",
            "America/Argentina/Buenos_Aires, LATIN_AMERICA", "America/Bogota, LATIN_AMERICA",
            "Australia/Sydney, OCEANIA", "Pacific/Auckland, OCEANIA",
    })
    void mapsTimeZonesToRegions(String timeZone, Region expected) {
        assertEquals(Optional.of(expected), Region.fromTimeZone(timeZone));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"UTC", "Etc/GMT+3", "Antarctica/McMurdo", "nonsense"})
    void unknownWhenThereIsNoRegion(String timeZone) {
        assertEquals(Optional.empty(), Region.fromTimeZone(timeZone));
    }
}
