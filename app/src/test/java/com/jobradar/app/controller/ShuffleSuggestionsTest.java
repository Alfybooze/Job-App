package com.jobradar.app.controller;

import com.jobradar.app.model.AppUser;
import com.jobradar.app.repository.AppUserRepository;
import com.jobradar.app.repository.JobMatchRepository;
import com.jobradar.app.repository.JobSearchRepository;
import com.jobradar.app.service.AiMatchReviewer;
import com.jobradar.app.service.CurrentUserService;
import com.jobradar.app.service.JobScanService;
import com.jobradar.app.service.JobStore;
import com.jobradar.app.service.MatchNotifier;
import com.jobradar.app.service.SuggestedBoards;
import com.jobradar.app.service.source.CareerBoardClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The search form's Shuffle button may only get a new mix once the cooldown has passed. */
class ShuffleSuggestionsTest {

    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final JobSearchRepository searches = mock(JobSearchRepository.class);
    private final DashboardController controller = new DashboardController(currentUser, mock(AppUserRepository.class),
            searches, mock(JobMatchRepository.class), mock(JobStore.class), mock(JobScanService.class), List.of(),
            mock(AiMatchReviewer.class), mock(CareerBoardClient.class), mock(MatchNotifier.class), new SuggestedBoards(),
            new com.jobradar.app.service.ResumeReader(),
            new com.jobradar.app.service.BoardLinks(mock(com.jobradar.app.service.source.CareerPageReader.class)));

    private static final String SHOWN_AT = "jobradar.suggestionsShownAt";

    ShuffleSuggestionsTest() {
        AppUser user = new AppUser();
        when(currentUser.resolve(any())).thenReturn(user);
        when(searches.findByUserOrderByCreatedAtDesc(user)).thenReturn(List.of());
    }

    @Test
    void refusedRightAfterThePageLoaded() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SHOWN_AT, Instant.now());

        var response = controller.shuffleSuggestions(null, session, null);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        long retryIn = (Long) response.getBody().get("retryIn");
        assertTrue(retryIn > 100 && retryIn <= 120, "about 2 minutes left, was " + retryIn);
    }

    @Test
    void allowedAfterTwoMinutesAndRestartsTheCooldown() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SHOWN_AT, Instant.now().minus(SuggestedBoards.SHUFFLE_COOLDOWN).minusSeconds(1));

        var response = controller.shuffleSuggestions(null, session, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        List<SuggestionTab> tabs = (List<SuggestionTab>) response.getBody().get("tabs");
        assertFalse(tabs.isEmpty());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, controller.shuffleSuggestions(null, session, null).getStatusCode(),
                "a second shuffle straight away is refused");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shuffleLeadsWithTheBrowsersRegion() {
        MockHttpSession session = new MockHttpSession();

        var response = controller.shuffleSuggestions(null, session, "Africa/Lagos");

        List<SuggestionTab> tabs = (List<SuggestionTab>) response.getBody().get("tabs");
        assertEquals("Africa", tabs.getFirst().label());
    }

    @Test
    @SuppressWarnings("unchecked")
    void currentMixForATimeZoneHasNoCooldownAndIgnoresJunk() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SHOWN_AT, Instant.now());

        List<SuggestionTab> europe = (List<SuggestionTab>) controller.currentSuggestions(null, "Europe/Paris").get("tabs");
        List<SuggestionTab> junk = (List<SuggestionTab>) controller.currentSuggestions(null, "<script>").get("tabs");

        assertEquals("Europe", europe.getFirst().label());
        assertFalse(junk.stream().anyMatch(t -> t.label().equals("Europe") || t.label().equals("Africa")));
    }
}
