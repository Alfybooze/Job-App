package com.jobradar.app.service.mail;

/** One email to one person, with a plain-text and an HTML body. The sender address belongs to the transport. */
public record OutgoingEmail(String to, String subject, String text, String html) {
}
