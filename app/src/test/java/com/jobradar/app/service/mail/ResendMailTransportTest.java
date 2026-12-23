package com.jobradar.app.service.mail;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ResendMailTransportTest {

    private final RestClient.Builder builder = RestClient.builder()
            .baseUrl(ResendMailTransport.BASE_URL)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer re_test");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ResendMailTransport transport =
            new ResendMailTransport(builder.build(), "JobRadar <alerts@example.com>");

    private static final OutgoingEmail EMAIL =
            new OutgoingEmail("me@example.com", "JobRadar: 1 new job", "plain", "<p>html</p>");

    @Test
    void postsTheEmailToResend() {
        server.expect(requestTo(ResendMailTransport.BASE_URL + "/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer re_test"))
                .andExpect(content().json("""
                        {"from": "JobRadar <alerts@example.com>", "to": ["me@example.com"],
                         "subject": "JobRadar: 1 new job", "text": "plain", "html": "<p>html</p>"}
                        """))
                .andRespond(withSuccess("{\"id\":\"abc\"}", MediaType.APPLICATION_JSON));

        transport.send(EMAIL);

        server.verify();
    }

    @Test
    void unverifiedDomainExplainsWhatToFix() {
        server.expect(requestTo(ResendMailTransport.BASE_URL + "/emails"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body("""
                        {"statusCode":403,"name":"validation_error","message":"The example.com domain is not verified."}
                        """));

        MailDeliveryException e = assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));

        assertTrue(e.getMessage().contains("HTTP 403"), e.getMessage());
        assertTrue(e.getMessage().contains("The example.com domain is not verified"), e.getMessage());
        assertTrue(e.getMessage().contains("MAIL_FROM"), e.getMessage());
    }

    @Test
    void badKeyPointsAtTheKey() {
        server.expect(requestTo(ResendMailTransport.BASE_URL + "/emails"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"message\":\"API key is invalid\"}"));

        MailDeliveryException e = assertThrows(MailDeliveryException.class, () -> transport.send(EMAIL));

        assertTrue(e.getMessage().contains("RESEND_API_KEY"), e.getMessage());
    }
}
