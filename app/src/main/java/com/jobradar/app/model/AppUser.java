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
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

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

    /**
     * The text of the resume the user uploaded (see ResumeReader). The AI scores matches against it; null until
     * a resume is uploaded. Replaces the old typed-in "profile" column, which is no longer read.
     */
    @Column(columnDefinition = "text")
    private String resumeText;

    /** The uploaded resume's file name, shown in Settings. */
    private String resumeFileName;

    private Instant resumeUploadedAt;

    public boolean hasResume() {
        return resumeText != null;
    }

    /** The resume's file type for its icon, e.g. "PDF" or "DOCX". */
    public String resumeFileType() {
        if (resumeFileName == null || resumeFileName.lastIndexOf('.') < 0) {
            return "DOC";
        }
        String ext = resumeFileName.substring(resumeFileName.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        return ext.isEmpty() || ext.length() > 4 ? "DOC" : ext;
    }

    /** When the resume was uploaded, e.g. "4 Dec 2026"; null if unknown. */
    public String resumeUploadedOn() {
        return resumeUploadedAt == null ? null : UPLOAD_DATE.format(resumeUploadedAt);
    }

    private static final DateTimeFormatter UPLOAD_DATE =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC);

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
