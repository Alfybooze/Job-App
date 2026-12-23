package com.jobradar.app.config;

import com.jobradar.app.service.mail.MailTransport;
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
 * Picks how email is sent. Resend (RESEND_API_KEY) wins over SMTP (MAIL_USERNAME and MAIL_PASSWORD), because it goes
 * over HTTPS and so also works on hosts that block SMTP. With neither set, email is off.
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

        JavaMailSender sender = smtp.getIfAvailable();
        if (sender != null && hasText(env.getProperty("spring.mail.username"))
                && hasText(env.getProperty("spring.mail.password"))) {
            log.info("Email via SMTP ({})", env.getProperty("spring.mail.host"));
            return new SmtpMailTransport(sender, properties.mail().from());
        }

        log.info("Email is off: set RESEND_API_KEY (or MAIL_USERNAME and MAIL_PASSWORD for SMTP) to turn it on");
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

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
