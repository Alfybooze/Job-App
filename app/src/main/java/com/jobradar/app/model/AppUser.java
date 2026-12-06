package com.jobradar.app.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A user who signed in with Google. "user" is reserved in Postgres, hence the table name. */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Google's stable account id (the OIDC "sub" claim). */
    @Column(nullable = false, unique = true)
    private String googleSub;

    @Column(nullable = false)
    private String email;

    private String name;

    private String pictureUrl;

    /** Whether to email new matches after each scan (needs spring.mail.* configured). */
    private boolean emailAlerts = true;

    /** Free text about the user (skills, experience, what they want). Claude scores matches against it. */
    @Column(length = MAX_PROFILE)
    private String profile;

    public static final int MAX_PROFILE = 4000;

    /** First name for greetings, e.g. "Alex" from "Alex Smith"; falls back to the part of the email before "@". */
    public String firstName() {
        if (name != null && !name.isBlank()) {
            return name.strip().split("\\s+")[0];
        }
        return email == null ? "there" : email.substring(0, Math.max(0, email.indexOf('@')));
    }

    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
