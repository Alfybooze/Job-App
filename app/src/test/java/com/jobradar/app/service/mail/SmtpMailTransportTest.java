package com.jobradar.app.service.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmtpMailTransportTest {

    /** Builds real MIME messages but records them instead of connecting to a mail server. */
    static class RecordingSender extends JavaMailSenderImpl {
        final List<MimeMessage> sent = new ArrayList<>();
        RuntimeException failWith;

        @Override
        public void send(MimeMessage... messages) {
            if (failWith != null) {
                throw failWith;
            }
            sent.addAll(List.of(messages));
        }
    }

    private final RecordingSender sender = new RecordingSender();
    private final SmtpMailTransport transport = new SmtpMailTransport(sender, "jobradar@example.com");
    private static final OutgoingEmail EMAIL = new OutgoingEmail("me@example.com", "Hi", "plain", "<p>html</p>");

    @Test
    void sendsAMimeMessage() throws MessagingException {
        transport.send(EMAIL);

        MimeMessage message = sender.sent.getFirst();
        assertEquals("Hi", message.getSubject());
        assertEquals("me@example.com", message.getAllRecipients()[0].toString());
        assertEquals("jobradar@example.com", message.getFrom()[0].toString());
    }

    @Test
    void connectTimeoutBlamesTheNetworkNotTheCredentials() {
        MessagingException connect = new MessagingException("Couldn't connect to host",
                new SocketTimeoutException("Connect timed out"));
        sender.failWith = new MailSendException(Map.of(new Object(), connect));

        MailDeliveryException e = assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));

        assertTrue(e.getMessage().contains("RESEND_API_KEY"), e.getMessage());
    }

    @Test
    void otherFailuresPointAtTheCredentials() {
        sender.failWith = new MailSendException("535 Username and Password not accepted");

        MailDeliveryException e = assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));

        assertTrue(e.getMessage().contains("MAIL_PASSWORD"), e.getMessage());
    }
}
