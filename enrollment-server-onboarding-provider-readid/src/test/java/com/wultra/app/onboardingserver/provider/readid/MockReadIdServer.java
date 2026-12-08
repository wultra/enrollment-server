/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2026 Wultra s.r.o.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.wultra.app.onboardingserver.provider.readid;

import com.wultra.core.rest.client.base.DefaultRestClient;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientConfiguration;
import com.wultra.core.rest.client.base.RestClientException;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MockWebServer based ReadID mock server issuing numbered tokens per access key and answering API calls with configured responses.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class MockReadIdServer extends Dispatcher implements AutoCloseable {

    static final String SERVER_ACCESS_KEY = "server-key-6f1c2a";
    static final String SDK_ACCESS_KEY = "sdk-key-9b3e7d";
    static final long EXPIRES_IN_SECONDS = 604_800;

    private final MockWebServer server = new MockWebServer();
    private final List<RecordedRequest> requests = new ArrayList<>();
    private final Map<String, AtomicInteger> tokenCounters = new LinkedHashMap<>();
    private final Map<String, MockResponse> apiResponses = new LinkedHashMap<>();
    private final Map<String, MockResponse> numberedTokenResponses = new LinkedHashMap<>();
    private MockResponse tokenResponse;

    MockReadIdServer() throws IOException {
        server.setDispatcher(this);
        server.start();
    }

    String baseUrl() {
        return "http://localhost:" + server.getPort();
    }

    RestClient restClient(final Duration responseTimeout) throws RestClientException {
        final RestClientConfiguration config = new RestClientConfiguration();
        config.setBaseUrl(baseUrl());
        config.setResponseTimeout(responseTimeout);
        final HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        config.setDefaultHttpHeaders(headers);
        return new DefaultRestClient(config);
    }

    RestClient restClient() throws RestClientException {
        return restClient(Duration.ofSeconds(5));
    }

    static String tokenValue(final String accessKey, final int number) {
        return (SERVER_ACCESS_KEY.equals(accessKey) ? "srv" : "sdk") + "-tkn-" + number + "-c41d";
    }

    /**
     * Override the token endpoint response; {@code null} restores numbered tokens.
     */
    synchronized void tokenResponse(final MockResponse response) {
        this.tokenResponse = response;
    }

    /**
     * Answer the n-th token request of the access key with the response instead of issuing a numbered token.
     */
    synchronized void tokenResponse(final String accessKey, final int number, final MockResponse response) {
        numberedTokenResponses.put(accessKey + " " + number, response);
    }

    /**
     * Answer requests whose method matches and path contains the fragment.
     */
    synchronized void respond(final String method, final String pathFragment, final MockResponse response) {
        apiResponses.put(method + " " + pathFragment, response);
    }

    /**
     * Answer requests whose method matches, path contains the fragment and bearer token is the given one; takes precedence over {@link #respond(String, String, MockResponse)}.
     */
    synchronized void respond(final String method, final String pathFragment, final String token, final MockResponse response) {
        apiResponses.put(method + " " + pathFragment + " Bearer " + token, response);
    }

    synchronized List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    synchronized List<RecordedRequest> tokenRequests(final String accessKey) {
        return requests.stream()
                .filter(it -> it.getPath() != null && it.getPath().startsWith("/oauth/token"))
                .filter(it -> accessKey.equals(it.getHeader("X-Innovalor-Authorization")))
                .toList();
    }

    synchronized List<RecordedRequest> apiRequests() {
        return requests.stream()
                .filter(it -> it.getPath() != null && !it.getPath().startsWith("/oauth/token"))
                .toList();
    }

    void stop() throws IOException {
        server.shutdown();
    }

    @Override
    public void close() throws IOException {
        server.shutdown();
    }

    @Override
    public synchronized MockResponse dispatch(final RecordedRequest request) {
        requests.add(request);
        final String path = request.getPath() == null ? "" : request.getPath();
        if (path.startsWith("/oauth/token")) {
            if (tokenResponse != null) {
                return tokenResponse;
            }
            final String accessKey = request.getHeader("X-Innovalor-Authorization");
            final int number = tokenCounters.computeIfAbsent(String.valueOf(accessKey), k -> new AtomicInteger()).incrementAndGet();
            final MockResponse numbered = numberedTokenResponses.get(accessKey + " " + number);
            if (numbered != null) {
                return numbered;
            }
            return json(200, """
                    {"access_token":"%s","token_type":"Bearer","expires_in":%d,"scope":"readid"}
                    """.formatted(tokenValue(accessKey, number), EXPIRES_IN_SECONDS));
        }
        final String authorization = request.getHeader("Authorization");
        final MockResponse tokenSpecific = findApiResponse(request.getMethod(), path, authorization);
        if (tokenSpecific != null) {
            return tokenSpecific;
        }
        final MockResponse generic = findApiResponse(request.getMethod(), path, null);
        return generic != null ? generic : new MockResponse().setResponseCode(500);
    }

    private MockResponse findApiResponse(final String method, final String path, final String authorization) {
        return apiResponses.entrySet().stream()
                .filter(it -> {
                    final String[] key = it.getKey().split(" ", 3);
                    final String keyAuthorization = key.length > 2 ? key[2] : null;
                    return key[0].equals(method) && path.contains(key[1])
                            && (authorization == null ? keyAuthorization == null : authorization.equals(keyAuthorization));
                })
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    static MockResponse json(final int status, final String body) {
        return new MockResponse()
                .setResponseCode(status)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody(body);
    }

    static MockResponse status(final int status) {
        return new MockResponse().setResponseCode(status);
    }

    /**
     * Clock moved explicitly by tests.
     */
    static final class MutableClock extends Clock {

        private Instant instant = Instant.parse("2026-01-01T10:00:00Z");

        void advance(final Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
