package com.jobradar.app.service;

import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.repository.JobSearchRepository;
import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.CareerBoardClient;
import com.jobradar.app.service.source.FetchedJob;
import com.jobradar.app.service.source.JobSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The bot itself. On a schedule it:
 * 1. collects the keywords from every active saved search,
 * 2. asks each job source for postings (once per keyword if the source can search, otherwise once),
 * 3. stores postings it hasn't seen before,
 * 4. matches the new postings against every active search,
 * 5. has the AI score unreviewed matches against each user's resume (if AI is on),
 * 6. emails each user the matches they haven't been sent yet (if email is set up).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobScanService {

    private final List<JobSource> sources;
    private final JobSearchRepository searches;
    private final JobStore store;
    private final MatchNotifier notifier;
    private final AiMatchReviewer reviewer;
    private final CareerBoardClient boardClient;

    /**
     * Shortest gap between two reads of the same company board. Just under the 30-minute scan interval, so every
     * scheduled scan reads each board, while repeated "Scan now" clicks don't.
     */
    private static final Duration BOARD_INTERVAL = Duration.ofMinutes(25);

    /**
     * Shortest gap between two reads of a careers page that isn't on a known platform. Reading one can take an AI
     * call, and such pages change rarely, so they're read every couple of hours.
     */
    private static final Duration PAGE_INTERVAL = Duration.ofHours(2);

    /** When each (source, keyword) pair was last fetched, so we respect each API's minInterval. */
    private final Map<String, Instant> lastFetched = new ConcurrentHashMap<>();
    private final ReentrantLock running = new ReentrantLock();

    @Scheduled(fixedDelayString = "${jobradar.scan-interval:PT30M}", initialDelayString = "${jobradar.initial-delay:PT30S}")
    public void scheduledScan() {
        scan();
    }

    /** Starts a scan in the background (used by the "Scan now" button). */
    @Async
    public void scanAsync() {
        scan();
    }

    public void scan() {
        if (!running.tryLock()) {
            log.info("Scan already running, skipping");
            return;
        }
        try {
            doScan();
        } catch (RuntimeException e) {
            log.error("Scan failed", e);
        }
        try {
            // Score first, so the email can show the AI's fit scores.
            reviewer.reviewPending();
            notifier.notifyPending();
        } catch (RuntimeException e) {
            log.error("Review or email after scan failed", e);
        } finally {
            running.unlock();
        }
    }

    private void doScan() {
        List<JobSearch> active = searches.findByActiveTrue();
        if (active.isEmpty()) {
            log.debug("No active searches, nothing to scan");
            return;
        }
        // Searches limited to company job boards don't need the general boards.
        Set<String> keywords = new LinkedHashSet<>();
        Set<CareerBoard> boards = new LinkedHashSet<>();
        for (JobSearch s : active) {
            List<CareerBoard> own = s.boardList();
            if (own.isEmpty()) {
                keywords.addAll(s.keywordList());
            } else {
                boards.addAll(own);
            }
        }

        List<FetchedJob> fetched = new ArrayList<>();
        if (!keywords.isEmpty()) {
            for (JobSource source : sources) {
                if (!source.isEnabled()) {
                    continue;
                }
                if (source.supportsKeywordSearch()) {
                    keywords.forEach(k -> fetched.addAll(fetchIfDue(source, k)));
                } else {
                    fetched.addAll(fetchIfDue(source, null));
                }
            }
        }
        boards.forEach(b -> fetched.addAll(fetchBoardIfDue(b)));

        List<JobPosting> newPostings = store.saveNew(fetched);
        List<JobMatch> newMatches = store.match(newPostings, active);
        log.info("Scan done: {} fetched, {} new postings, {} new matches", fetched.size(), newPostings.size(), newMatches.size());
    }

    private List<FetchedJob> fetchBoardIfDue(CareerBoard board) {
        Instant last = lastFetched.get(board.spec());
        if (last != null && last.plus(board.isPage() ? PAGE_INTERVAL : BOARD_INTERVAL).isAfter(Instant.now())) {
            return List.of();
        }
        lastFetched.put(board.spec(), Instant.now());
        List<FetchedJob> jobs = boardClient.fetch(board).orElseGet(() -> {
            log.warn("Could not read job board {}", board.spec());
            return List.of();
        });
        log.debug("{} returned {} jobs", board.spec(), jobs.size());
        return jobs;
    }

    private List<FetchedJob> fetchIfDue(JobSource source, String keyword) {
        String key = source.name() + ":" + (keyword == null ? "*" : keyword);
        Instant last = lastFetched.get(key);
        if (last != null && last.plus(source.minInterval()).isAfter(Instant.now())) {
            return List.of();
        }
        lastFetched.put(key, Instant.now());
        try {
            List<FetchedJob> jobs = source.fetch(keyword);
            log.debug("{} returned {} jobs", key, jobs.size());
            return jobs;
        } catch (RuntimeException e) {
            log.warn("Fetching {} failed: {}", key, e.getMessage());
            return List.of();
        }
    }
}
