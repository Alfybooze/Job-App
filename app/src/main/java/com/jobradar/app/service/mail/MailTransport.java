package com.jobradar.app.service.mail;

/**
 * How emails leave the app: Resend's HTTPS API when RESEND_API_KEY is set, otherwise SMTP when MAIL_USERNAME and
 * MAIL_PASSWORD are set. See {@link com.jobradar.app.config.MailConfig}.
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
            throw new IllegalStateException("Email isn't set up on this server: set RESEND_API_KEY "
                    + "(or MAIL_USERNAME and MAIL_PASSWORD for SMTP).");
        }
    };

    default boolean isEnabled() {
        return true;
    }

    /** Sends the email, or throws {@link MailDeliveryException} with a message the user can act on. */
    void send(OutgoingEmail email);
}
