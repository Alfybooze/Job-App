package com.jobradar.app.service.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Sends email through Resend's HTTPS API (https://resend.com/docs/api-reference/emails/send-email).
 * Works on hosts that block outgoing SMTP, such as Railway below the Pro plan.
 */
public class ResendMailTransport implements MailTransport {

    public static final String BASE_URL = "https://api.resend.com";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient client;
    private final String from;

    /** @param client a client with Resend's base URL and the {@code Authorization: Bearer <key>} header set */
    public ResendMailTransport(RestClient client, String from) {
        this.client = client;
        this.from = from;
    }

    public String from() {
        return from;
    }

    @Override
    public void send(OutgoingEmail email) {
        String body;
        try {
            body = JSON.writeValueAsString(Map.of(
                    "from", from,
                    "to", List.of(email.to()),
                    "subject", email.subject(),
                    "text", email.text(),
                    "html", email.html()));
        } catch (JsonProcessingException e) {
            throw new MailDeliveryException("Could not build the email: " + e.getOriginalMessage(), e);
        }
        try {
            client.post()
                    .uri("/emails")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new MailDeliveryException(describe(e), e);
        } catch (RestClientException e) {
            throw new MailDeliveryException("Couldn't reach Resend: " + e.getMessage(), e);
        }
    }

    /** Turns Resend's error into something the admin can act on. */
    private String describe(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String detail = errorMessage(e.getResponseBodyAsString());
        String hint = switch (status) {
            case 401 -> " Check RESEND_API_KEY.";
            case 403 -> " Resend only sends from a domain you've verified at resend.com/domains: set MAIL_FROM to an "
                    + "address on it. (The test sender onboarding@resend.dev only delivers to your own Resend account's "
                    + "address.)";
            case 422 -> " Check that MAIL_FROM is a valid address, like JobRadar <alerts@yourdomain.com>.";
            case 429 -> " Resend's rate limit was hit; it will be retried after the next scan.";
            default -> "";
        };
        return "Resend rejected the email (HTTP " + status + ")" + (detail.isEmpty() ? "." : ": " + detail) + hint;
    }

    private static String errorMessage(String responseBody) {
        try {
            JsonNode node = JSON.readTree(responseBody == null || responseBody.isBlank() ? "{}" : responseBody);
            String message = node.path("message").asText("");
            return message.endsWith(".") ? message.substring(0, message.length() - 1) : message;
        } catch (JsonProcessingException e) {
            return "";
        }
    }
}
