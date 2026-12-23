package com.jobradar.app.service;

import com.jobradar.app.model.AppUser;
import com.jobradar.app.model.JobMatch;
import com.jobradar.app.model.JobPosting;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.repository.JobMatchRepository;
import com.jobradar.app.service.mail.MailDeliveryException;
import com.jobradar.app.service.mail.MailTransport;
import com.jobradar.app.service.mail.OutgoingEmail;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchNotifierTest {

    /** Records emails instead of sending them. */
    static class RecordingTransport implements MailTransport {
        final List<OutgoingEmail> sent = new ArrayList<>();
        boolean fail;

        @Override
        public void send(OutgoingEmail email) {
            if (fail) {
                throw new MailDeliveryException("connection refused");
            }
            sent.add(email);
        }
    }

    private final RecordingTransport transport = new RecordingTransport();
    private final JobMatchRepository matches = mock(JobMatchRepository.class);
    private final JobStore store = mock(JobStore.class);
    private final MatchNotifier notifier = new MatchNotifier(transport, matches, store);

    @Test
    void emailsEachUserTheirPendingMatchesBestFitFirst() {
        AppUser user = user();
        JobMatch weak = match(user, 1L, "Java Developer", 20, null);
        JobMatch strong = match(user, 2L, "Backend <Engineer> & Lead", 91, "Strong Spring Boot overlap.");
        when(matches.findToNotify(any())).thenReturn(List.of(weak, strong));

        notifier.notifyPending();

        assertEquals(1, transport.sent.size());
        OutgoingEmail email = transport.sent.getFirst();
        assertEquals("JobRadar: 2 new jobs", email.subject());
        assertEquals("me@example.com", email.to());
        assertTrue(email.html().contains("Backend &lt;Engineer&gt; &amp; Lead"), "title is HTML-escaped");
        assertTrue(email.html().indexOf("Backend") < email.html().indexOf("Java Developer"), "best fit first");
        assertTrue(email.text().contains("Strong Spring Boot overlap."));
        verify(store).markNotified(List.of(weak, strong));
    }

    @Test
    void failedEmailIsNotMarkedSentSoItIsRetried() {
        AppUser user = user();
        when(matches.findToNotify(any())).thenReturn(List.of(match(user, 1L, "Java Developer", 50, null)));
        transport.fail = true;

        notifier.notifyPending();

        verify(store, never()).markNotified(any());
    }

    @Test
    void offUntilAProviderIsConfigured() {
        MatchNotifier off = new MatchNotifier(MailTransport.DISABLED, matches, store);
        assertFalse(off.isEnabled());
        off.notifyPending();
        verify(matches, never()).findToNotify(any());
        assertThrows(IllegalStateException.class, () -> off.sendTest(user()));
    }

    @Test
    void testEmailGoesToTheUser() {
        notifier.sendTest(user());
        assertEquals("me@example.com", transport.sent.getFirst().to());
        assertEquals("JobRadar: test email", transport.sent.getFirst().subject());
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
