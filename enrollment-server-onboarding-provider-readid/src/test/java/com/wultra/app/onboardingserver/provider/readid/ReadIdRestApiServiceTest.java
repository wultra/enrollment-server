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

import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test for {@link ReadIdRestApiService}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdRestApiServiceTest {

    private static final String SESSION_ID = "3F2504E0-4F89-11D3-9A0C-0305E82C3301";
    private static final String CANONICAL_SESSION_ID = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";

    private MockReadIdServer server;
    private ReadIdRestApiService tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockReadIdServer();
        final ReadIdConfigProperties properties = new ReadIdConfigProperties();
        properties.getRestClientConfig().setBaseUrl(server.baseUrl());
        final var restClient = new ReadIdConfig().readIdRestClient(properties);
        final var clock = new MockReadIdServer.MutableClock();
        tested = new ReadIdRestApiService(restClient,
                new ReadIdTokenProvider(restClient, SERVER_ACCESS_KEY, clock),
                new ReadIdTokenProvider(restClient, SDK_ACCESS_KEY, clock));
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "not-a-session",
            "3f2504e04f8911d39a0c0305e82c3301",
            "3f2504e0-4f89-11d3-9a0c-0305e82c330g",
            "3f2504e0-4f89-11d3-9a0c-0305e82c3301\n",
            "3f2504e0-4f89-11d3-9a0c-0305e82c3301/../x",
            "3f2504e0-4f89-11d3-9a0c-0305e82c3301')"
    })
    void rejectsInvalidSessionIdWithoutAnyHttpCall(final String sessionId) {
        assertThatThrownBy(() -> tested.getSession(sessionId)).isInstanceOf(DocumentVerificationException.class);
        assertThatThrownBy(() -> tested.finishSession(sessionId)).isInstanceOf(DocumentVerificationException.class);
        assertThatThrownBy(() -> tested.deleteSession(sessionId)).isInstanceOf(DocumentVerificationException.class);
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void getsSessionWithCanonicalIdAndServerToken() throws Exception {
        server.respond("GET", "Sessions", json(200, """
                {"sessionId":"%s"}""".formatted(CANONICAL_SESSION_ID)));

        assertThat(tested.getSession(SESSION_ID)).contains(CANONICAL_SESSION_ID);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(request.getRequestUrl().encodedPath()).isEqualTo("/odata/v1/ODataServlet/Sessions('" + CANONICAL_SESSION_ID + "')");
        assertThat(request.getRequestUrl().queryParameterNames()).containsExactly("$select");
        assertThat(request.getRequestUrl().queryParameter("$select")).isEqualTo(
                "sessionId,opaqueId,creationDate,finish,sessionType,serverVersion,consolidatedIdentityData,documentContent,nfcSession");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(request.getHeader("Accept")).isEqualTo("application/json");
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).isEmpty();
    }

    @Test
    void finishesSessionWithSdkToken() throws Exception {
        server.respond("POST", "/finish", json(200, "{}"));

        tested.finishSession(SESSION_ID);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getPath()).isEqualTo("/api/v1/sessions/" + CANONICAL_SESSION_ID + "/finish");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SDK_ACCESS_KEY, 1));
        assertThat(request.getHeader("Accept")).isEqualTo("application/json");
        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).isEmpty();
    }

    @Test
    void deletesSessionWithServerToken() throws Exception {
        server.respond("DELETE", "Sessions", status(204));

        tested.deleteSession(SESSION_ID);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getMethod()).isEqualTo("DELETE");
        assertThat(request.getPath()).isEqualTo("/odata/v1/ODataServlet/Sessions('" + CANONICAL_SESSION_ID + "')");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).isEmpty();
    }

    @Test
    void deleteOfUnknownSessionThrowsDocumentVerificationException() {
        server.respond("DELETE", "Sessions", json(404, "{}"));

        assertThatThrownBy(() -> tested.deleteSession(SESSION_ID)).isInstanceOf(DocumentVerificationException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "true,  403, DocumentVerificationException, 1",
            "true,  404, DocumentVerificationException, 1",
            "false, 403, DocumentVerificationException, 1",
            "false, 404, DocumentVerificationException, 1",
            "true,  401, RemoteCommunicationException,  2",
            "false, 401, RemoteCommunicationException,  2",
            "true,  429, RemoteCommunicationException,  1",
            "true,  500, RemoteCommunicationException,  1",
            "false, 503, RemoteCommunicationException,  1",
            "true,  422, RemoteCommunicationException,  1",
            "false, 422, RemoteCommunicationException,  1"
    })
    void mapsErrorStatusAndDropsTokenOnlyOnUnauthorized(final boolean getSession, final int status, final String expected, final int tokenRequests) {
        server.respond(getSession ? "GET" : "POST", getSession ? "Sessions" : "/finish", json(status, "{}"));
        final Class<?> expectedClass = expected.equals("DocumentVerificationException") ? DocumentVerificationException.class : RemoteCommunicationException.class;

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> {
                if (getSession) {
                    tested.getSession(SESSION_ID);
                } else {
                    tested.finishSession(SESSION_ID);
                }
            }).isInstanceOf(expectedClass);
        }

        assertThat(server.tokenRequests(getSession ? SERVER_ACCESS_KEY : SDK_ACCESS_KEY)).hasSize(tokenRequests);
    }
}
