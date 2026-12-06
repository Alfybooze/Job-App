package com.jobradar.app.repository;

import com.jobradar.app.model.JobSearch;
import com.jobradar.app.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobSearchRepository extends JpaRepository<JobSearch, Long> {

    List<JobSearch> findByActiveTrue();

    List<JobSearch> findByUserOrderByCreatedAtDesc(AppUser user);

    long countByUser(AppUser user);

    Optional<JobSearch> findByIdAndUser(Long id, AppUser user);
}
