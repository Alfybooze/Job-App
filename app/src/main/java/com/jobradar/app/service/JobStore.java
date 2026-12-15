package com.jobradar.app.service;

import com.jobradar.app.config.JobRadarProperties;
import com.jobradar.app.model.JobMatch;
import com.jobradar.app.repository.JobMatchRepository;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.repository.JobPostingRepository;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.FetchedJob;
import com.jobradar.app.service.source.Text;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Database side of a scan: saves new postings and records which searches they match. */
@Service
@RequiredArgsConstructor
public class JobStore {

    private final JobPostingRepository postings;
    private final JobMatchRepository matches;
    private final KeywordMatcher matcher;
    private final JobRadarProperties properties;

    /** Saves postings we haven't seen before and returns only those. */
    @Transactional
    public List<JobPosting> saveNew(Collection<FetchedJob> fetched) {
        List<JobPosting> saved = new ArrayList<>();
        Set<String> seenThisBatch = new HashSet<>();
        for (FetchedJob f : fetched) {
            if (!seenThisBatch.add(f.source() + ":" + f.externalId())
                    || postings.existsBySourceAndExternalId(f.source(), f.externalId())) {
                continue;
            }
            JobPosting p = new JobPosting();
            p.setSource(f.source());
            p.setExternalId(Text.truncate(f.externalId(), 255));
            p.setTitle(Text.truncate(f.title() == null ? "(untitled)" : f.title(), 500));
            p.setCompany(Text.truncate(f.company(), 255));
            p.setLocation(Text.truncate(f.location(), 255));
            p.setUrl(Text.truncate(f.url(), 2000));
            p.setDescription(f.description());
            p.setTags(Text.truncate(String.join(", ", f.tags()), 1000));
            p.setRemote(f.remote());
            p.setPostedAt(f.postedAt());
            saved.add(postings.save(p));
        }
        return saved;
    }

    /** Checks each posting against each search and stores new matches. */
    @Transactional
    public List<JobMatch> match(Collection<JobPosting> newPostings, Collection<JobSearch> searches) {
        List<JobMatch> created = new ArrayList<>();
        for (JobSearch search : searches) {
            for (JobPosting posting : newPostings) {
                KeywordMatcher.Result result = matcher.evaluate(search, posting);
                if (!result.matches() || matches.existsBySearchAndPosting(search, posting)) {
                    continue;
                }
                JobMatch m = new JobMatch();
                m.setSearch(search);
                m.setPosting(posting);
                m.setScore(result.score());
                m.setMatchedKeywords(String.join(", ", result.matchedKeywords()));
                created.add(matches.save(m));
            }
        }
        return created;
    }

    /** Runs a newly created search against postings we already have, so the user sees results right away. */
    @Transactional
    public List<JobMatch> matchExisting(JobSearch search) {
        List<CareerBoard> boards = search.boardList();
        if (!boards.isEmpty()) {
            // A company board is fetched whole, so everything stored from it is still a candidate.
            return match(postings.findBySourceIn(boards.stream().map(CareerBoard::spec).toList()), List.of(search));
        }
        Instant since = Instant.now().minus(properties.matchLookback());
        return match(postings.findByFetchedAtAfter(since), List.of(search));
    }

    /**
     * After a search is edited: drops its matches that no longer fit, rescores the rest, and adds matches
     * from postings we already have. Matches kept keep their AI review and aren't emailed again.
     *
     * @return the new matches
     */
    @Transactional
    public List<JobMatch> rematch(JobSearch search) {
        for (JobMatch m : matches.findBySearch(search)) {
            KeywordMatcher.Result result = matcher.evaluate(search, m.getPosting());
            if (result.matches()) {
                m.setScore(result.score());
                m.setMatchedKeywords(String.join(", ", result.matchedKeywords()));
            } else {
                matches.delete(m);
            }
        }
        matches.flush();
        return matchExisting(search);
    }

    @Transactional
    public void markNotified(Collection<JobMatch> notified) {
        for (JobMatch m : notified) {
            matches.findById(m.getId()).ifPresent(managed -> managed.setNotified(true));
        }
    }
}
