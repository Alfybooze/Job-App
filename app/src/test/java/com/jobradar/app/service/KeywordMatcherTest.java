package com.jobradar.app.service;

import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KeywordMatcherTest {

    private final KeywordMatcher matcher = new KeywordMatcher();

    @Test
    void matchesWholeWordsAndRanksTitleHigher() {
        JobSearch search = search("backend, java, spring boot");
        JobPosting posting = posting("Backend Java Developer", "We use Spring-Boot and Postgres.", "Berlin", false);

        KeywordMatcher.Result r = matcher.evaluate(search, posting);

        assertThat(r.matches()).isTrue();
        assertThat(r.matchedKeywords()).containsExactly("backend", "java", "spring boot");
        assertThat(r.score()).isEqualTo(3 + 3 + 1);
    }

    @Test
    void javaDoesNotMatchJavascript() {
        assertThat(matcher.evaluate(search("java"), posting("JavaScript Engineer", "React and TypeScript", null, true)).matches())
                .isFalse();
    }

    @Test
    void excludeKeywordsRejectPosting() {
        JobSearch search = search("java");
        search.setExcludeKeywords("senior");
        assertThat(matcher.evaluate(search, posting("Senior Java Engineer", "", null, true)).matches()).isFalse();
    }

    @Test
    void allModeNeedsEveryKeyword() {
        JobSearch search = search("java, kotlin");
        search.setMatchMode(JobSearch.MatchMode.ALL);
        assertThat(matcher.evaluate(search, posting("Java Developer", "", null, true)).matches()).isFalse();
        assertThat(matcher.evaluate(search, posting("Java Developer", "Some Kotlin too", null, true)).matches()).isTrue();
    }

    @Test
    void locationFilterLetsRemoteJobsThrough() {
        JobSearch search = search("java");
        search.setLocation("London");
        assertThat(matcher.evaluate(search, posting("Java Dev", "", "Berlin, Germany", false)).matches()).isFalse();
        assertThat(matcher.evaluate(search, posting("Java Dev", "", "London, UK", false)).matches()).isTrue();
        assertThat(matcher.evaluate(search, posting("Java Dev", "", "Anywhere", true)).matches()).isTrue();
    }

    @Test
    void remoteJobsLimitedToAnotherRegionAreRejected() {
        JobSearch search = search("java");
        search.setLocation("Lagos, Nigeria, Africa");
        // Open to everyone
        assertThat(matches(search, "Remote", true)).isTrue();
        assertThat(matches(search, "Worldwide", true)).isTrue();
        assertThat(matches(search, null, true)).isTrue();
        assertThat(matches(search, "Remote - Global", true)).isTrue();
        // Limited to somewhere else
        assertThat(matches(search, "Remote - US", true)).isFalse();
        assertThat(matches(search, "USA Only", true)).isFalse();
        assertThat(matches(search, "Anywhere in the US", true)).isFalse();
        assertThat(matches(search, "Europe", true)).isFalse();
        assertThat(matches(search, "San Francisco, CA; Remote", true)).isFalse();
        // Limited to one of the search's places
        assertThat(matches(search, "Remote (Africa)", true)).isTrue();
        assertThat(matches(search, "Remote - Nigeria", true)).isTrue();
    }

    @Test
    void regionLimitedRemoteJobMatchesSomeoneInThatRegion() {
        JobSearch search = search("java");
        search.setLocation("US");
        assertThat(matches(search, "Anywhere in the US", true)).isTrue();
        assertThat(matches(search, "Remote - US", true)).isTrue();
    }

    @Test
    void onSiteJobsMustBeInOneOfTheListedPlaces() {
        JobSearch search = search("java");
        search.setLocation("Lagos, Abuja");
        assertThat(matches(search, "Lagos, Nigeria", false)).isTrue();
        assertThat(matches(search, "Abuja", false)).isTrue();
        assertThat(matches(search, "Accra, Ghana", false)).isFalse();
        assertThat(matches(search, null, false)).isFalse();
    }

    @Test
    void placesMatchAsWholeWords() {
        JobSearch search = search("java");
        search.setLocation("UK");
        assertThat(matches(search, "Kyiv, Ukraine", false)).isFalse();
        assertThat(matches(search, "London, UK", false)).isTrue();
    }

    private boolean matches(JobSearch search, String location, boolean remote) {
        return matcher.evaluate(search, posting("Java Dev", "", location, remote)).matches();
    }

    @Test
    void remoteOnlyRejectsOnSiteJobs() {
        JobSearch search = search("java");
        search.setRemoteOnly(true);
        assertThat(matcher.evaluate(search, posting("Java Dev", "", "London", false)).matches()).isFalse();
    }

    private static JobSearch search(String keywords) {
        JobSearch s = new JobSearch();
        s.setKeywords(keywords);
        return s;
    }

    private static JobPosting posting(String title, String description, String location, boolean remote) {
        JobPosting p = new JobPosting();
        p.setTitle(title);
        p.setDescription(description);
        p.setLocation(location);
        p.setRemote(remote);
        return p;
    }
}
