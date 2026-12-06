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
    void unrestrictedRemoteJobsNeedIncludeRemote() {
        JobSearch search = search("java");
        search.setLocation("London");
        assertThat(matches(search, "Berlin, Germany", false)).isFalse();
        assertThat(matches(search, "London, UK", false)).isTrue();
        assertThat(matches(search, "Anywhere", true)).isFalse();
        search.setIncludeRemote(true);
        assertThat(matches(search, "Anywhere", true)).isTrue();
        assertThat(matches(search, "London, UK", false)).isTrue();
        assertThat(matches(search, "Berlin, Germany", false)).isFalse();
    }

    @Test
    void remoteJobsLimitedToAnotherRegionAreRejected() {
        JobSearch search = search("java");
        search.setLocation("Lagos, Nigeria, Africa");
        search.setIncludeRemote(true);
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

    @Test
    void includeRemoteWithNoPlacesMeansOnlyUnrestrictedRemoteJobs() {
        JobSearch search = search("java");
        search.setIncludeRemote(true);
        assertThat(matches(search, "Remote", true)).isTrue();
        assertThat(matches(search, "Worldwide", true)).isTrue();
        assertThat(matches(search, null, true)).isTrue();
        assertThat(matches(search, "Remote - US", true)).isFalse();
        assertThat(matches(search, "Anywhere in Europe", true)).isFalse();
        assertThat(matches(search, "Lagos", false)).isFalse();
    }

    @Test
    void includeRemoteStillNeedsTheKeywords() {
        JobSearch search = search("java, python");
        search.setLocation("Nigeria");
        search.setIncludeRemote(true);
        assertThat(matcher.evaluate(search, posting("C++ Engineer", "Modern C++ and CUDA.", "Remote", true)).matches()).isFalse();
        assertThat(matcher.evaluate(search, posting("C# Developer", ".NET and Azure.", "Worldwide", true)).matches()).isFalse();
        assertThat(matcher.evaluate(search, posting("Python Developer", "Django.", "Worldwide", true)).matches()).isTrue();
    }

    @Test
    void noPlacesAndNoIncludeRemoteMeansAnyJob() {
        JobSearch search = search("java");
        assertThat(matches(search, "Lagos", false)).isTrue();
        assertThat(matches(search, "Remote - US", true)).isTrue();
        assertThat(matches(search, "Remote", true)).isTrue();
    }

    @Test
    void nigeriaWithIncludeRemote() {
        JobSearch search = search("java");
        search.setLocation("Nigeria");
        search.setIncludeRemote(true);
        assertThat(matches(search, "Lagos, Nigeria", false)).isTrue();       // on-site in Nigeria
        assertThat(matches(search, "Remote, Nigeria", true)).isTrue();       // remote, limited to Nigeria
        assertThat(matches(search, "Worldwide", true)).isTrue();             // remote, open to anyone
        assertThat(matches(search, "San Francisco", true)).isFalse();        // remote, but US only
        assertThat(matches(search, "London, UK", false)).isFalse();          // on-site elsewhere
    }

    @Test
    void descriptionCanLimitARemoteJob() {
        JobSearch us = search("java");
        us.setLocation("US");
        us.setIncludeRemote(true);
        JobSearch nigeria = search("java");
        nigeria.setLocation("Lagos, Nigeria");
        nigeria.setIncludeRemote(true);
        JobSearch anywhere = search("java");
        anywhere.setIncludeRemote(true);

        JobPosting ukOnly = posting("Java Dev", "Fully remote. You must be based in the UK.", "Remote", true);
        assertThat(matcher.evaluate(us, ukOnly).matches()).isFalse();
        assertThat(matcher.evaluate(nigeria, ukOnly).matches()).isFalse();
        assertThat(matcher.evaluate(anywhere, ukOnly).matches()).isFalse();

        JobPosting usOnly = posting("Java Dev", "Remote, US only.", "Remote", true);
        assertThat(matcher.evaluate(us, usOnly).matches()).isTrue();
        assertThat(matcher.evaluate(nigeria, usOnly).matches()).isFalse();

        JobPosting open = posting("Java Dev", "Work from anywhere. Our customers are in the US.", "Remote", true);
        assertThat(matcher.evaluate(us, open).matches()).isTrue();
        assertThat(matcher.evaluate(nigeria, open).matches()).isTrue();
        assertThat(matcher.evaluate(anywhere, open).matches()).isTrue();
    }

    @Test
    void placesMatchInAnySpelling() {
        JobSearch search = search("java");
        search.setLocation("US");
        assertThat(matches(search, "New York, United States", false)).isTrue();
        assertThat(matches(search, "Remote - USA", true)).isTrue();
    }

    private boolean matches(JobSearch search, String location, boolean remote) {
        return matcher.evaluate(search, posting("Java Dev", "", location, remote)).matches();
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
