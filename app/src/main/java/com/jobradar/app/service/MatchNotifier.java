package com.jobradar.app.service;

import com.jobradar.app.config.JobRadarProperties;
import com.jobradar.app.model.AppUser;
import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.repository.JobMatchRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Emails each user a digest of the matches they haven't been sent yet. Runs after every scan.
 * A failed email is retried on the next scan, for matches up to {@link #RETRY_WINDOW} old.
 * Every email is sent from one app account (MAIL_USERNAME / MAIL_PASSWORD) to the user's Google login
 * address. Until those are set, matches only show up on the dashboard.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MatchNotifier {

    /** Matches older than this are never emailed, e.g. ones found while email was switched off. */
    private static final Duration RETRY_WINDOW = Duration.ofHours(24);

    /** Longest list in one email; the rest are on the dashboard. */
    private static final int MAX_JOBS_PER_EMAIL = 50;

    private final ObjectProvider<JavaMailSender> mailSender;
    private final JobRadarProperties properties;
    private final JobMatchRepository matches;
    private final JobStore store;
    private final Environment env;

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    /** True when the sender account is configured (MAIL_USERNAME and MAIL_PASSWORD). */
    public boolean isEnabled() {
        return mailSender.getIfAvailable() != null
                && hasText(env.getProperty("spring.mail.username"))
                && hasText(env.getProperty("spring.mail.password"));
    }

    /** Emails every user with alerts on their matches that haven't been emailed yet. */
    public void notifyPending() {
        if (!isEnabled()) {
            return;
        }
        JavaMailSender sender = mailSender.getObject();
        List<JobMatch> pending = matches.findToNotify(Instant.now().minus(RETRY_WINDOW));
        Map<Long, List<JobMatch>> byUser = pending.stream().collect(Collectors.groupingBy(
                m -> m.getSearch().getUser().getId(), LinkedHashMap::new, Collectors.toList()));

        int sent = 0;
        for (List<JobMatch> userMatches : byUser.values()) {
            AppUser user = userMatches.getFirst().getSearch().getUser();
            try {
                sender.send(buildDigest(sender, user, userMatches));
                store.markNotified(userMatches);
                sent++;
            } catch (MailException | MessagingException e) {
                log.warn("Could not email user {} (will retry next scan): {}", user.getId(), e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("Emailed {} user(s) about {} new match(es)", sent, pending.size());
        }
    }

    /** Sends a short test email so a user can check that alerts reach them. */
    public void sendTest(AppUser user) throws MessagingException {
        if (!isEnabled()) {
            throw new IllegalStateException("Email isn't set up on this server: set MAIL_USERNAME and MAIL_PASSWORD.");
        }
        JavaMailSender sender = mailSender.getObject();
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(properties.mail().from());
        helper.setTo(user.getEmail());
        helper.setSubject("JobRadar: test email");
        helper.setText("Email alerts are working. You'll get an email like this whenever a scan finds new jobs "
                        + "matching your searches.",
                "<p>Email alerts are working. You'll get an email like this whenever a scan finds new jobs "
                        + "matching your searches.</p>");
        sender.send(message);
    }

    private MimeMessage buildDigest(JavaMailSender sender, AppUser user, List<JobMatch> userMatches)
            throws MessagingException {
        // Best AI fit first when Claude has scored them, then most keyword hits.
        List<JobMatch> sorted = userMatches.stream()
                .sorted(Comparator.comparing(JobMatch::getAiFit, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Comparator.comparingInt(JobMatch::getScore).reversed()))
                .toList();
        List<JobMatch> shown = sorted.subList(0, Math.min(MAX_JOBS_PER_EMAIL, sorted.size()));
        int hidden = sorted.size() - shown.size();

        StringBuilder text = new StringBuilder("New jobs matching your searches:\n\n");
        StringBuilder html = new StringBuilder("""
                <div style="font-family:system-ui,sans-serif;font-size:15px;color:#1d2330;max-width:640px">
                <p>New jobs matching your searches:</p>
                """);
        for (JobMatch m : shown) {
            JobPosting p = m.getPosting();
            String where = describeWhere(p);

            text.append("- ");
            if (m.getAiFit() != null) {
                text.append("[fit ").append(m.getAiFit()).append("] ");
            }
            text.append(p.getTitle()).append(where).append('\n');
            if (m.getAiReason() != null) {
                text.append("  ").append(m.getAiReason()).append('\n');
            }
            text.append("  matched: ").append(m.getMatchedKeywords()).append(" | via ").append(p.getSource())
                    .append("\n  ").append(p.getUrl()).append("\n\n");

            html.append("<div style=\"padding:10px 0;border-bottom:1px solid #e5e7eb\">");
            if (m.getAiFit() != null) {
                html.append("<span style=\"display:inline-block;min-width:28px;text-align:center;font-weight:600;")
                        .append("border:1px solid ").append(fitColor(m.getAiFit())).append(";color:")
                        .append(fitColor(m.getAiFit())).append(";border-radius:6px;padding:1px 5px;margin-right:6px\">")
                        .append(m.getAiFit()).append("</span>");
            }
            html.append("<a href=\"").append(esc(p.getUrl())).append("\" style=\"color:#2563eb;font-weight:600\">")
                    .append(esc(p.getTitle())).append("</a>")
                    .append("<span style=\"color:#6b7280\">").append(esc(where)).append("</span>");
            if (m.getAiReason() != null) {
                html.append("<div>").append(esc(m.getAiReason())).append("</div>");
            }
            html.append("<div style=\"color:#6b7280;font-size:13px\">matched: ").append(esc(m.getMatchedKeywords()))
                    .append(" · via ").append(esc(p.getSource())).append("</div></div>");
        }
        if (hidden > 0) {
            text.append("...and ").append(hidden).append(" more on your dashboard.\n");
            html.append("<p>...and ").append(hidden).append(" more on your dashboard.</p>");
        }
        String footer = "You get these because email alerts are on in JobRadar. Untick \"Email me new matches\" on "
                + "your dashboard to stop them.";
        text.append('\n').append(footer).append('\n');
        html.append("<p style=\"color:#6b7280;font-size:13px\">").append(esc(footer)).append("</p></div>");

        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(properties.mail().from());
        helper.setTo(user.getEmail());
        helper.setSubject("JobRadar: " + sorted.size() + " new job" + (sorted.size() == 1 ? "" : "s"));
        helper.setText(text.toString(), html.toString());
        return message;
    }

    private static String describeWhere(JobPosting p) {
        StringBuilder s = new StringBuilder();
        if (p.getCompany() != null && !p.getCompany().isBlank()) {
            s.append(" at ").append(p.getCompany());
        }
        if (p.getLocation() != null && !p.getLocation().isBlank()) {
            s.append(" (").append(p.getLocation()).append(')');
        } else if (p.isRemote()) {
            s.append(" (Remote)");
        }
        return s.toString();
    }

    private static String fitColor(int fit) {
        return fit >= 70 ? "#15803d" : fit >= 40 ? "#2563eb" : "#6b7280";
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}
