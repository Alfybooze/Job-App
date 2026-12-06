package com.jobradar.app.repository;

import com.jobradar.app.model.JobPosting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface JobPostingRepository extends JpaRepository<JobPosting, Long> {

    boolean existsBySourceAndExternalId(String source, String externalId);

    List<JobPosting> findByFetchedAtAfter(Instant since);

    List<JobPosting> findBySourceIn(Collection<String> sources);
}
