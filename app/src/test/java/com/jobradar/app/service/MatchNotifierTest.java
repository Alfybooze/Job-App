package com.jobradar.app.service;

import com.jobradar.app.config.JobRadarProperties;
import com.jobradar.app.model.AppUser;
import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.repository.JobMatchRepository;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchNotifierTest {

    /** Builds real MIME messages but records them instead of connecting to a mail server. */
    static class RecordingSender extends JavaMailSenderImpl {
        final List<MimeMessage> sent = new ArrayList<>();
        boolean fail;

        @Override
        public void send(MimeMessage... messages) {
            if (fail) {
                throw new MailSendException("connection refused");
            }
            sent.addAll(List.of(messages));
        }
    }

    private final RecordingSender sender = new RecordingSender();
    private final JobMatchRepository matches = mock(JobMatchRepository.class);
    private final JobStore store = mock(JobStore.class);
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("spring.mail.username", "jobradar@example.com")
            .withProperty("spring.mail.password", "secret");
    private MatchNotifier notifier;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        when(provider.getObject()).thenReturn(sender);
        JobRadarProperties props = new JobRadarProperties(Duration.ofDays(14),
                new JobRadarProperties.Adzuna(null, null, "gb"),
                new JobRadarProperties.Mail("jobradar@example.com"),
                new JobRadarProperties.Ai("openai/gpt-oss-120b", 50));
        notifier = new MatchNotifier(provider, props, matches, store, env);
    }

    @Test
    void emailsEachUserTheirPendingMatchesBestFitFirst() throws Exception {
        AppUser user = user();
        JobMatch weak = match(user, 1L, "Java Developer", 20, null);
        JobMatch strong = match(user, 2L, "Backend <Engineer> & Lead", 91, "Strong Spring Boot overlap.");
        when(matches.findToNotify(any())).thenReturn(List.of(weak, strong));

        notifier.notifyPending();

        assertEquals(1, sender.sent.size());
        MimeMessage message = sender.sent.getFirst();
        assertEquals("JobRadar: 2 new jobs", message.getSubject());
        assertEquals("me@example.com", message.getAllRecipients()[0].toString());
        String raw = raw(message);
        assertTrue(raw.contains("Backend &lt;Engineer&gt; &amp; Lead"), "title is HTML-escaped");
        assertTrue(raw.indexOf("Backend") < raw.indexOf("Java Developer"), "best fit first");
        assertTrue(raw.contains("Strong Spring Boot overlap."));
        verify(store).markNotified(List.of(weak, strong));
    }

    @Test
    void failedEmailIsNotMarkedSentSoItIsRetried() {
        AppUser user = user();
        when(matches.findToNotify(any())).thenReturn(List.of(match(user, 1L, "Java Developer", 50, null)));
        sender.fail = true;

        notifier.notifyPending();

        verify(store, never()).markNotified(any());
    }

    @Test
    void offUntilSenderAccountIsConfigured() {
        env.setProperty("spring.mail.password", "");
        assertFalse(notifier.isEnabled());
        notifier.notifyPending();
        verify(matches, never()).findToNotify(any());
    }

    private static String raw(MimeMessage message) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(message.getContent() instanceof MimeMultipart);
        message.writeTo(out);
        return out.toString(java.nio.charset.StandardCharsets.UTF_8)
                .replace("=\r\n", "").replace("=3D", "=").replace("=20", " ");
    }

    private static AppUser user() {
        AppUser user = new AppUser();
        user.setId(7L);
        user.setEmail("me@example.com");
        return user;
    }

    private static JobMatch match(AppUser user, long id, String title, Integer fit, String reason) {
        JobSearch search = new JobSearch();
        search.setUser(user);
        JobPosting posting = new JobPosting();
        posting.setTitle(title);
        posting.setCompany("Acme");
        posting.setUrl("https://jobs.example.com/" + id);
        posting.setSource("greenhouse:acme");
        JobMatch m = new JobMatch();
        m.setId(id);
        m.setSearch(search);
        m.setPosting(posting);
        m.setMatchedKeywords("java");
        m.setAiFit(fit);
        m.setAiReason(reason);
        return m;
    }
}
