package com.jobradar.app.repository;

import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.model.AppUser;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface JobMatchRepository extends JpaRepository<JobMatch, Long> {

    boolean existsBySearchAndPosting(JobSearch search, JobPosting posting);

    List<JobMatch> findBySearch(JobSearch search);

    List<JobMatch> findTop200BySearch_UserOrderByMatchedAtDescScoreDesc(AppUser user);

    long countBySearch_User(AppUser user);

    long countBySearch_UserAndMatchedAtAfter(AppUser user, Instant since);

    @Modifying
    @Query("delete from JobMatch m where m.search = :search")
    void deleteBySearch(JobSearch search);

    /** Matches not emailed yet, found since the given time, for users who want email alerts. */
    @Query("select m from JobMatch m where m.notified = false and m.matchedAt > :since and m.search.user.emailAlerts = true")
    List<JobMatch> findToNotify(Instant since);

    /** Matches the AI hasn't reviewed yet, for users who have uploaded a resume. Newest first. */
    @Query("select m from JobMatch m where m.aiFit is null and m.search.user.resumeText is not null order by m.matchedAt desc")
    List<JobMatch> findUnreviewed(Limit limit);

    /** Forgets the AI's reviews for a user, e.g. after they upload a new resume. */
    @Transactional
    @Modifying
    @Query("update JobMatch m set m.aiFit = null, m.aiReason = null where m.search in (select s from JobSearch s where s.user = :user)")
    int clearAiReviews(AppUser user);
}
