package com.jobradar.app.config;

import com.jobradar.app.service.mail.MailTransport;
import com.jobradar.app.service.mail.RelayMailTransport;
import com.jobradar.app.service.mail.ResendMailTransport;
import com.jobradar.app.service.mail.SmtpMailTransport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Picks how email is sent, first match wins: Resend (RESEND_API_KEY), the mail relay in mail-relay/ (MAIL_RELAY_URL
 * and MAIL_RELAY_SECRET), then SMTP (MAIL_USERNAME and MAIL_PASSWORD). The first two go over HTTPS, so they also work
 * on hosts that block SMTP, such as Railway. With none set, email is off.
 */
@Slf4j
@Configuration
public class MailConfig {

    /** Resend's shared test sender. It only delivers to the address of the Resend account that owns the key. */
    static final String RESEND_TEST_SENDER = "JobRadar <onboarding@resend.dev>";

    @Bean
    public MailTransport mailTransport(Environment env, JobRadarProperties properties,
                                       ObjectProvider<JavaMailSender> smtp) {
        String resendKey = env.getProperty("RESEND_API_KEY");
        if (hasText(resendKey)) {
            String from = env.getProperty("MAIL_FROM");
            if (!hasText(from)) {
                from = RESEND_TEST_SENDER;
                log.warn("Email via Resend, from its test sender: it only reaches your own Resend account's address. "
                        + "Verify a domain at resend.com/domains and set MAIL_FROM to send to everyone.");
            } else {
                log.info("Email via Resend, from {}", from);
            }
            return new ResendMailTransport(resendClient(resendKey.strip()), from);
        }

        String relayUrl = env.getProperty("MAIL_RELAY_URL");
        String relaySecret = env.getProperty("MAIL_RELAY_SECRET");
        if (hasText(relayUrl) && hasText(relaySecret)) {
            String base = relayUrl.strip().replaceAll("/+$", "");
            log.info("Email via the mail relay at {}", base);
            return new RelayMailTransport(relayClient(base, relaySecret.strip()), Duration.ofSeconds(5));
        }
        if (hasText(relayUrl) != hasText(relaySecret)) {
            log.warn("Mail relay is off: set both MAIL_RELAY_URL and MAIL_RELAY_SECRET");
        }

        JavaMailSender sender = smtp.getIfAvailable();
        if (sender != null && hasText(env.getProperty("spring.mail.username"))
                && hasText(env.getProperty("spring.mail.password"))) {
            log.info("Email via SMTP ({})", env.getProperty("spring.mail.host"));
            return new SmtpMailTransport(sender, properties.mail().from());
        }

        log.info("Email is off: set MAIL_RELAY_URL and MAIL_RELAY_SECRET, RESEND_API_KEY, or MAIL_USERNAME and "
                + "MAIL_PASSWORD to turn it on");
        return MailTransport.DISABLED;
    }

    private static RestClient resendClient(String apiKey) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return RestClient.builder()
                .requestFactory(factory)
                .baseUrl(ResendMailTransport.BASE_URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .defaultHeader(HttpHeaders.USER_AGENT, "JobRadar/0.1")
                .build();
    }

    /** A free Render service can take most of a minute to wake up, so wait well past that for a reply. */
    private static RestClient relayClient(String baseUrl, String secret) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(30));
        factory.setReadTimeout(Duration.ofSeconds(90));
        return RestClient.builder()
                .requestFactory(factory)
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + secret)
                .defaultHeader(HttpHeaders.USER_AGENT, "JobRadar/0.1")
                .build();
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
