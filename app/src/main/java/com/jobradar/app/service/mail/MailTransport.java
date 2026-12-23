package com.jobradar.app.service.mail;

/**
 * How emails leave the app: Resend's HTTPS API (RESEND_API_KEY), JobRadar's own mail relay (MAIL_RELAY_URL and
 * MAIL_RELAY_SECRET), or SMTP (MAIL_USERNAME and MAIL_PASSWORD), in that order. See
 * {@link com.jobradar.app.config.MailConfig}.
 */
public interface MailTransport {

    /** Used when no email provider is configured. */
    MailTransport DISABLED = new MailTransport() {
        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public void send(OutgoingEmail email) {
            throw new IllegalStateException("Email isn't set up on this server: set MAIL_RELAY_URL and "
                    + "MAIL_RELAY_SECRET, RESEND_API_KEY, or MAIL_USERNAME and MAIL_PASSWORD for SMTP.");
        }
    };

    default boolean isEnabled() {
        return true;
    }

    /** Called when a scan starts, a while before any email is sent, e.g. to wake a sleeping relay. */
    default void warmUp() {
    }

    /** Sends the email, or throws {@link MailDeliveryException} with a message the user can act on. */
    void send(OutgoingEmail email);
}
