package com.jobradar.app.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A company careers page on no known job board platform, whose jobs are read from the page itself. Searches refer
 * to it as {@code page:<id>}. Keeps what the page looked like last time, so an unchanged page isn't read again.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class CareerPage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The address as the user gave it, normalized (https, no fragment). */
    @Column(nullable = false, unique = true, length = 2000)
    private String url;

    /** Hash of the page's job-relevant content when its jobs were last read. */
    @Column(length = 64)
    private String fingerprint;

    /** The jobs found on the page then, as JSON, reused while the page doesn't change. */
    @Column(columnDefinition = "text")
    private String jobsJson;

    private Instant checkedAt;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
