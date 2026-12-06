package com.jobradar.app.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.time.Duration;
import java.util.zip.GZIPInputStream;

@Configuration
public class HttpConfig {

    /**
     * Shared HTTP client for the job board APIs, with timeouts so one slow API can't stall a scan.
     * Asks for gzip: some boards send every job with its full description (OpenAI's Ashby board is
     * 6.5 MB, 1.6 MB compressed), which on a slow connection otherwise runs into the read timeout.
     */
    @Bean
    public RestClient jobSourceRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, "JobRadar/0.1 (job alert bot)")
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().set(HttpHeaders.ACCEPT_ENCODING, "gzip");
                    ClientHttpResponse response = execution.execute(request, body);
                    String encoding = response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING);
                    return "gzip".equalsIgnoreCase(encoding) ? new GunzippedResponse(response) : response;
                })
                .build();
    }

    /** A response whose gzip body is unpacked as it's read. The plain HTTP client doesn't do this itself. */
    private static final class GunzippedResponse implements ClientHttpResponse {

        private final ClientHttpResponse delegate;
        private final HttpHeaders headers = new HttpHeaders();
        private InputStream body;

        GunzippedResponse(ClientHttpResponse delegate) {
            this.delegate = delegate;
            headers.putAll(delegate.getHeaders());
            headers.remove(HttpHeaders.CONTENT_ENCODING);
            headers.remove(HttpHeaders.CONTENT_LENGTH);   // that was the compressed length
        }

        @Override
        public InputStream getBody() throws IOException {
            if (body == null) {
                PushbackInputStream raw = new PushbackInputStream(delegate.getBody());
                int first = raw.read();
                if (first == -1) {
                    body = InputStream.nullInputStream();   // empty body: nothing to unzip
                } else {
                    raw.unread(first);
                    body = new GZIPInputStream(raw);
                }
            }
            return body;
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public void close() {
            delegate.close();
        }
    }
}
