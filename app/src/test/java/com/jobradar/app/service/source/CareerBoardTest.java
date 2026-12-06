package com.jobradar.app.service.source;

import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.service.KeywordMatcher;
import com.jobradar.app.service.source.CareerBoard.Platform;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CareerBoardTest {

    @Test
    void findsBoardFromItsOwnLink() {
        assertEquals(Optional.of(new CareerBoard(Platform.LEVER, "palantir")),
                CareerBoardClient.findBoardIn("https://jobs.lever.co/palantir"));
        assertEquals(Optional.of(new CareerBoard(Platform.GREENHOUSE, "anthropic")),
                CareerBoardClient.findBoardIn("https://job-boards.greenhouse.io/anthropic/jobs/5456619008"));
        assertEquals(Optional.of(new CareerBoard(Platform.GREENHOUSE, "acme")),
                CareerBoardClient.findBoardIn("https://boards.greenhouse.io/embed/job_board?for=acme"));
        assertEquals(Optional.of(new CareerBoard(Platform.ASHBY, "linear")),
                CareerBoardClient.findBoardIn("https://jobs.ashbyhq.com/linear"));
    }

    @Test
    void picksTheBoardACareersPageLinksToMost() {
        String page = """
                <a href="https://jobs.ashbyhq.com/notion/1">Job 1</a>
                <a href="https://jobs.ashbyhq.com/notion/2">Job 2</a>
                <a href="https://jobs.lever.co/partner">Our partner is hiring</a>""";
        assertEquals(Optional.of(new CareerBoard(Platform.ASHBY, "notion")), CareerBoardClient.findBoardIn(page));
    }

    @Test
    void findsNothingOnAnOrdinaryPage() {
        assertTrue(CareerBoardClient.findBoardIn("<html>Welcome to example.com</html>").isEmpty());
    }

    @Test
    void specRoundTrips() {
        CareerBoard board = new CareerBoard(Platform.GREENHOUSE, "Anthropic");
        assertEquals("greenhouse:anthropic", board.spec());
        assertEquals(Optional.of(board), CareerBoard.parse("greenhouse:anthropic"));
        assertTrue(CareerBoard.parse("remotive").isEmpty());
        assertTrue(CareerBoard.parse("nonsense:acme").isEmpty());
    }

    @Test
    void searchWithSitesOnlyMatchesPostingsFromThoseSites() {
        KeywordMatcher matcher = new KeywordMatcher();
        JobSearch search = new JobSearch();
        search.setKeywords("engineer");
        search.setSites("greenhouse:anthropic");

        assertTrue(matcher.evaluate(search, posting("greenhouse:anthropic")).matches());
        assertFalse(matcher.evaluate(search, posting("lever:palantir")).matches());
        assertFalse(matcher.evaluate(search, posting("remotive")).matches());

        search.setSites(null);
        assertTrue(matcher.evaluate(search, posting("remotive")).matches());
        assertFalse(matcher.evaluate(search, posting("greenhouse:anthropic")).matches());
    }

    private static JobPosting posting(String source) {
        JobPosting p = new JobPosting();
        p.setSource(source);
        p.setTitle("Software Engineer");
        p.setRemote(true);
        return p;
    }
}
