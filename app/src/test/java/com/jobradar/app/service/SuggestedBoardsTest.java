package com.jobradar.app.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SuggestedBoardsTest {

    private final SuggestedBoards boards = new SuggestedBoards();

    private static List<String> names(List<SuggestedBoards.Group> groups) {
        return groups.stream().flatMap(g -> g.suggestions().stream()).map(SuggestedBoards.Suggestion::name).toList();
    }

    private static List<String> labels(List<SuggestedBoards.Group> groups) {
        return groups.stream().map(SuggestedBoards.Group::label).toList();
    }

    @Test
    void samePickWithinHalfAnHour() {
        Instant start = Instant.parse("2026-12-15T10:00:00Z");
        assertEquals(names(boards.at(start, Region.AFRICA)),
                names(boards.at(start.plusSeconds(29 * 60 + 59), Region.AFRICA)));
    }

    @Test
    void pickChangesBetweenSlots() {
        Instant start = Instant.parse("2026-12-15T10:00:00Z");
        int changed = 0;
        for (int i = 1; i <= 10; i++) {
            if (!names(boards.at(start, null)).equals(
                    names(boards.at(start.plus(SuggestedBoards.ROTATION.multipliedBy(i)), null)))) {
                changed++;
            }
        }
        assertEquals(10, changed);
    }

    @Test
    void usersRegionComesFirst() {
        for (Region region : Region.values()) {
            assertEquals(region.label(), labels(boards.current(region)).getFirst());
        }
        assertFalse(labels(boards.current(Region.AFRICA)).contains("Europe"), "only the user's own region");
    }

    @Test
    void noRegionalGroupWhenTheRegionIsUnknown() {
        List<String> labels = labels(boards.current(null));
        for (Region region : Region.values()) {
            assertFalse(labels.contains(region.label()), region.label());
        }
    }

    @Test
    void everyRegionRotatesBecauseItsPoolIsBiggerThanItShows() {
        Set<Region> covered = SuggestedBoards.regionalSizes().keySet();
        assertEquals(Set.of(Region.values()), covered, "every region has companies");
        SuggestedBoards.regionalSizes().forEach((region, size) ->
                assertTrue(size[0] > size[1], region + " shows all " + size[0] + " of its companies, so it never changes"));

        // And the regional pick does change between slots.
        Instant start = Instant.parse("2026-12-15T10:00:00Z");
        Set<List<String>> picks = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            picks.add(boards.at(start.plus(SuggestedBoards.ROTATION.multipliedBy(i)), Region.AFRICA)
                    .getFirst().suggestions().stream().map(SuggestedBoards.Suggestion::name).toList());
        }
        assertTrue(picks.size() > 1, "Africa's pick never changed");
    }

    @Test
    void everyGroupHasSuggestionsWithoutRepeats() {
        for (Region region : Region.values()) {
            for (SuggestedBoards.Group g : boards.current(region)) {
                assertFalse(g.suggestions().isEmpty(), g.label());
                assertEquals(g.suggestions().size(), new HashSet<>(g.suggestions()).size(), g.label());
            }
        }
    }

    @Test
    void noCompanyIsListedTwice() {
        Set<String> specs = new HashSet<>();
        for (SuggestedBoards.Suggestion s : SuggestedBoards.all()) {
            assertTrue(specs.add(s.board().spec()), "listed twice: " + s.board().spec());
        }
        assertNotEquals(0, specs.size());
    }
}
