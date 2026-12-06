package com.jobradar.app.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A job posting fetched from one of the sources. (source, externalId) is unique, so each job is stored once. */
@Entity
@Table(
        uniqueConstraints = @UniqueConstraint(columnNames = {"source", "externalId"}),
        indexes = @Index(columnList = "fetchedAt"))
@Getter
@Setter
@NoArgsConstructor
public class JobPosting {

    public static final int MAX_DESCRIPTION = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String source;

    @Column(nullable = false)
    private String externalId;

    @Column(nullable = false, length = 500)
    private String title;

    private String company;

    private String location;

    @Column(nullable = false, length = 2000)
    private String url;

    /** Plain-text description, truncated to {@link #MAX_DESCRIPTION} characters. */
    @Column(length = MAX_DESCRIPTION)
    private String description;

    @Column(length = 1000)
    private String tags;

    private boolean remote;

    private Instant postedAt;

    @Column(nullable = false)
    private Instant fetchedAt = Instant.now();
}
