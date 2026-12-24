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

    @Test
    void samePickWithinHalfAnHour() {
        Instant start = Instant.parse("2026-12-15T10:00:00Z");
        assertEquals(names(boards.at(start)), names(boards.at(start.plusSeconds(29 * 60 + 59))));
    }

    @Test
    void pickChangesBetweenSlots() {
        Instant start = Instant.parse("2026-12-15T10:00:00Z");
        int changed = 0;
        for (int i = 1; i <= 10; i++) {
            if (!names(boards.at(start)).equals(names(boards.at(start.plus(SuggestedBoards.ROTATION.multipliedBy(i)))))) {
                changed++;
            }
        }
        assertEquals(10, changed);
    }

    @Test
    void everyGroupHasSuggestionsWithoutRepeats() {
        for (SuggestedBoards.Group g : boards.current()) {
            assertFalse(g.suggestions().isEmpty(), g.label());
            assertEquals(g.suggestions().size(), new HashSet<>(g.suggestions()).size(), g.label());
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
