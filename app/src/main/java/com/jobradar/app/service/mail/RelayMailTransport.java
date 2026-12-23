package com.jobradar.app.service.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.Map;

/**
 * Sends email through JobRadar's own mail relay (the mail-relay folder), which passes it on to Gmail SMTP. For
 * hosts that block outgoing SMTP. The relay may sleep on a free host, so this wakes it at the start of each scan,
 * waits for it, and retries once.
 */
@Slf4j
public class RelayMailTransport implements MailTransport {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient client;
    private final Duration retryDelay;

    /**
     * @param client     a client with the relay's base URL, its {@code Authorization: Bearer <secret>} header and a
     *                   read timeout long enough for the relay to wake up
     * @param retryDelay how long to wait before the one retry
     */
    public RelayMailTransport(RestClient client, Duration retryDelay) {
        this.client = client;
        this.retryDelay = retryDelay;
    }

    /** Pings the relay so a sleeping one starts booting. Never fails. */
    @Override
    public void warmUp() {
        try {
            client.get().uri("/health").retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.debug("Mail relay wake-up ping failed: {}", e.getMessage());
        }
    }

    @Override
    public void send(OutgoingEmail email) {
        String body;
        try {
            body = JSON.writeValueAsString(Map.of(
                    "to", email.to(), "subject", email.subject(), "text", email.text(), "html", email.html()));
        } catch (JsonProcessingException e) {
            throw new MailDeliveryException("Could not build the email: " + e.getOriginalMessage(), e);
        }
        try {
            post(body);
        } catch (MailDeliveryException e) {
            if (!(e.getCause() instanceof RestClientException cause) || !isTemporary(cause)) {
                throw e;
            }
            log.info("Mail relay didn't answer ({}), retrying once", e.getMessage());
            sleep(retryDelay);
            post(body);
        }
    }

    private void post(String body) {
        try {
            client.post()
                    .uri("/send")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String detail = errorMessage(e.getResponseBodyAsString());
            String hint = status == 401 ? " MAIL_RELAY_SECRET must match the relay's RELAY_SECRET." : "";
            throw new MailDeliveryException("The mail relay refused the email (HTTP " + status + ")"
                    + (detail.isEmpty() ? "." : ": " + detail + ".") + hint, e);
        } catch (RestClientException e) {
            throw new MailDeliveryException("Couldn't reach the mail relay at MAIL_RELAY_URL: " + e.getMessage(), e);
        }
    }

    /** Timeouts, a waking host's 502/503/504, and Gmail's temporary refusals are worth one retry. */
    private static boolean isTemporary(RestClientException e) {
        if (e instanceof RestClientResponseException r) {
            int status = r.getStatusCode().value();
            return status == 502 || status == 503 || status == 504;
        }
        return true;   // no response at all: connection refused or timed out
    }

    private static void sleep(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String errorMessage(String responseBody) {
        try {
            JsonNode node = JSON.readTree(responseBody == null || responseBody.isBlank() ? "{}" : responseBody);
            String message = node.path("error").asText("");
            return message.endsWith(".") ? message.substring(0, message.length() - 1) : message;
        } catch (JsonProcessingException e) {
            return "";
        }
    }
}
