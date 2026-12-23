package com.jobradar.app.service.mail;

/** An email could not be sent. The message is meant to be shown to the user as is. */
public class MailDeliveryException extends RuntimeException {

    public MailDeliveryException(String message) {
        super(message);
    }

    public MailDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
