package com.jobradar.app.model;

import com.jobradar.app.model.JobSearch;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A posting that matched one of a user's saved searches. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"search_id", "posting_id"}))
@Getter
@Setter
@NoArgsConstructor
public class JobMatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private JobSearch search;

    @ManyToOne(optional = false)
    private JobPosting posting;

    /** Higher is better: keyword hits in the title count more than hits in the description. */
    private int score;

    /** Comma-separated keywords that were found. */
    @Column(length = 500)
    private String matchedKeywords;

    @Column(nullable = false)
    private Instant matchedAt = Instant.now();

    private boolean notified;

    /** Claude's 0-100 rating of how well the job fits the user's profile; null until reviewed. */
    private Integer aiFit;

    /** Claude's one-sentence reason for {@link #aiFit}. */
    @Column(length = 500)
    private String aiReason;
}
