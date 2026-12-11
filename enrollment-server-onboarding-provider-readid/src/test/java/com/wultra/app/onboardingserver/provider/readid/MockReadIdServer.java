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
import java.time.*;
import java.util.*;

/**
 * ReadID mock server. Token requests get queued responses or numbered tokens, API calls get the queued responses of
 * the first matching method and path fragment (the last one is repeated), otherwise HTTP 500.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class MockReadIdServer extends Dispatcher implements AutoCloseable {

    static final String SERVER_ACCESS_KEY = "server-key-6f1c2a";
    static final String SDK_ACCESS_KEY = "sdk-key-9b3e7d";
    static final long EXPIRES_IN_SECONDS = 604_800;

    private final MockWebServer server = new MockWebServer();
    private final List<RecordedRequest> requests = new ArrayList<>();
    private final Map<String, Deque<MockResponse>> apiResponses = new LinkedHashMap<>();
    private final Deque<MockResponse> tokenResponses = new ArrayDeque<>();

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
        return new DefaultRestClient(config);
    }

    static String tokenValue(final String accessKey, final int number) {
        return (SERVER_ACCESS_KEY.equals(accessKey) ? "srv" : "sdk") + "-tkn-" + number + "-c41d";
    }

    synchronized void tokenResponse(final MockResponse... responses) {
        tokenResponses.addAll(List.of(responses));
    }

    synchronized void respond(final String method, final String pathFragment, final MockResponse... responses) {
        apiResponses.put(method + " " + pathFragment, new ArrayDeque<>(List.of(responses)));
    }

    synchronized void reset() {
        requests.clear();
        apiResponses.clear();
        tokenResponses.clear();
    }

    synchronized List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    synchronized List<RecordedRequest> tokenRequests(final String accessKey) {
        return requests.stream().filter(it -> accessKey.equals(it.getHeader("X-Innovalor-Authorization"))).toList();
    }

    synchronized List<RecordedRequest> apiRequests() {
        return requests.stream().filter(it -> it.getHeader("X-Innovalor-Authorization") == null).toList();
    }

    @Override
    public void close() throws IOException {
        server.shutdown();
    }

    @Override
    public synchronized MockResponse dispatch(final RecordedRequest request) {
        requests.add(request);
        final String accessKey = request.getHeader("X-Innovalor-Authorization");
        if (accessKey != null) {
            if (!tokenResponses.isEmpty()) {
                return tokenResponses.poll();
            }
            return json(200, """
                    {"access_token":"%s","expires_in":%d}""".formatted(tokenValue(accessKey, tokenRequests(accessKey).size()), EXPIRES_IN_SECONDS));
        }
        return apiResponses.entrySet().stream()
                .filter(it -> {
                    final String[] key = it.getKey().split(" ", 2);
                    return key[0].equals(request.getMethod()) && String.valueOf(request.getPath()).contains(key[1]);
                })
                .map(it -> it.getValue().size() > 1 ? it.getValue().poll() : it.getValue().peek())
                .findFirst()
                .orElse(status(500));
    }

    static MockResponse json(final int status, final String body) {
        return status(status).setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE).setBody(body);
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
