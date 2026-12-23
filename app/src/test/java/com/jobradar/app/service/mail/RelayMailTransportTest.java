package com.jobradar.app.service.mail;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RelayMailTransportTest {

    private static final String RELAY = "https://relay.example.com";
    private static final OutgoingEmail EMAIL =
            new OutgoingEmail("me@example.com", "JobRadar: 1 new job", "plain", "<p>html</p>");

    private final RestClient.Builder builder = RestClient.builder()
            .baseUrl(RELAY)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer s3cret");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final RelayMailTransport transport = new RelayMailTransport(builder.build(), Duration.ZERO);

    @Test
    void postsTheEmailWithTheSecret() {
        server.expect(requestTo(RELAY + "/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer s3cret"))
                .andExpect(content().json("""
                        {"to": "me@example.com", "subject": "JobRadar: 1 new job", "text": "plain", "html": "<p>html</p>"}
                        """))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        transport.send(EMAIL);

        server.verify();
    }

    @Test
    void retriesOnceWhileASleepingRelayWakesUp() {
        server.expect(requestTo(RELAY + "/send")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(RELAY + "/send")).andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        transport.send(EMAIL);

        server.verify();
    }

    @Test
    void givesUpAfterTheRetry() {
        server.expect(ExpectedCount.times(2), requestTo(RELAY + "/send"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));
        server.verify();
    }

    @Test
    void wrongSecretIsNotRetriedAndSaysWhatToFix() {
        server.expect(ExpectedCount.once(), requestTo(RELAY + "/send"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"Wrong or missing relay secret\"}"));

        MailDeliveryException e = assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));

        assertTrue(e.getMessage().contains("Wrong or missing relay secret"), e.getMessage());
        assertTrue(e.getMessage().contains("MAIL_RELAY_SECRET"), e.getMessage());
        server.verify();
    }

    @Test
    void warmUpPingsHealthAndNeverThrows() {
        server.expect(requestTo(RELAY + "/health")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        transport.warmUp();

        server.verify();
    }
}
