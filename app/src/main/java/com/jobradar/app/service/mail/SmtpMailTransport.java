package com.jobradar.app.service.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** Sends email over SMTP with the spring.mail.* settings (MAIL_USERNAME / MAIL_PASSWORD). */
public class SmtpMailTransport implements MailTransport {

    private final JavaMailSender sender;
    private final String from;

    public SmtpMailTransport(JavaMailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void send(OutgoingEmail email) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email.to());
            helper.setSubject(email.subject());
            helper.setText(email.text(), email.html());
            sender.send(message);
        } catch (MessagingException e) {
            throw new MailDeliveryException("Could not build the email: " + e.getMessage(), e);
        } catch (MailException e) {
            throw new MailDeliveryException(describe(e), e);
        }
    }

    /** A connection that never opens is the host's network, not the credentials, so say so. */
    private static String describe(MailException e) {
        // A MailSendException keeps each message's failure apart from its own cause chain.
        List<Throwable> roots = new ArrayList<>(List.of(e));
        if (e instanceof MailSendException send) {
            roots.addAll(List.of(send.getMessageExceptions()));
        }
        for (Throwable root : roots) {
            for (Throwable t = root; t != null; t = t.getCause()) {
                if (t instanceof SocketTimeoutException || t instanceof ConnectException
                        || t instanceof UnknownHostException) {
                    return "Couldn't connect to the mail server (" + t.getMessage() + "). Many hosts, including "
                            + "Railway below the Pro plan, block outgoing SMTP: set RESEND_API_KEY to send over "
                            + "HTTPS instead.";
                }
            }
        }
        return e.getMessage() + ". Check MAIL_USERNAME and MAIL_PASSWORD (for Gmail, an App Password).";
    }
}
