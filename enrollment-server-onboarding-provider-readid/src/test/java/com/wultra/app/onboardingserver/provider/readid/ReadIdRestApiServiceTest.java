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
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SDK_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SERVER_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.json;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.status;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.tokenValue;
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
        // production REST client configuration incl. default headers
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

    @Test
    void canonicalizesSessionIdToLowerCase() throws Exception {
        assertThat(ReadIdRestApiService.canonicalSessionId(SESSION_ID)).isEqualTo(CANONICAL_SESSION_ID);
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
    void rejectsInvalidSessionId(final String sessionId) {
        assertThatThrownBy(() -> ReadIdRestApiService.canonicalSessionId(sessionId))
                .isInstanceOf(DocumentVerificationException.class);
    }

    @ParameterizedTest
    @EnumSource(Operation.class)
    void rejectsInvalidSessionIdWithoutAnyHttpCall(final Operation operation) {
        assertThatThrownBy(() -> operation.call(tested, "3f2504e0')/x"))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(server.requests()).isEmpty();
    }

    @Test
    void getsSessionWithCanonicalIdAndServerToken() throws Exception {
        server.respond("GET", "Sessions", json(200, "{\"sessionId\":\"" + CANONICAL_SESSION_ID + "\"}"));

        assertThat(tested.getSession(SESSION_ID)).contains(CANONICAL_SESSION_ID);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(rawPath(request)).isEqualTo("/odata/v1/ODataServlet/Sessions('" + CANONICAL_SESSION_ID + "')");
        final HttpUrl url = request.getRequestUrl();
        assertThat(url).isNotNull();
        assertThat(url.queryParameterNames()).containsExactly("$select");
        assertThat(url.queryParameterValues("$select")).containsExactly(
                "sessionId,opaqueId,creationDate,finish,sessionType,serverVersion,consolidatedIdentityData,documentContent,nfcSession");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(request.getHeader("Accept")).isEqualTo("application/json");
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).isEmpty();
    }

    @Test
    void finishesSessionWithSdkToken() throws Exception {
        server.respond("POST", "/api/v1/sessions/" + CANONICAL_SESSION_ID + "/finish", json(200, "{}"));

        tested.finishSession(SESSION_ID);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/api/v1/sessions/" + CANONICAL_SESSION_ID + "/finish");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SDK_ACCESS_KEY, 1));
        assertThat(request.getHeader("Accept")).isEqualTo("application/json");
        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).isEmpty();
    }

    @Test
    void getsFaceImageAsJpegWithServerToken() throws Exception {
        final byte[] image = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01};
        server.respond("GET", "/odata/v1/Streams/" + CANONICAL_SESSION_ID + "/faceImage/0", status(200)
                .setHeader("Content-Type", "image/jpeg")
                .setBody(new okio.Buffer().write(image)));

        assertThat(tested.getFaceImage(SESSION_ID)).isEqualTo(image);

        final RecordedRequest request = server.apiRequests().get(0);
        assertThat(request.getHeader("Accept")).isEqualTo("image/jpeg");
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
    }

    @ParameterizedTest
    @MethodSource("errorStatuses")
    void mapsErrorStatus(final Operation operation, final int status, final Class<? extends Exception> expected) {
        server.respond(operation.method, operation.pathFragment, json(status, "{}"));

        assertThatThrownBy(() -> operation.call(tested, SESSION_ID)).isInstanceOf(expected);
    }

    static Stream<Arguments> errorStatuses() {
        return Stream.of(
                Arguments.of(Operation.GET_SESSION, 404, DocumentVerificationException.class),
                Arguments.of(Operation.GET_SESSION, 403, DocumentVerificationException.class),
                Arguments.of(Operation.FINISH_SESSION, 404, DocumentVerificationException.class),
                Arguments.of(Operation.FINISH_SESSION, 403, DocumentVerificationException.class),
                Arguments.of(Operation.GET_FACE_IMAGE, 422, DocumentVerificationException.class),
                Arguments.of(Operation.GET_SESSION, 429, RemoteCommunicationException.class),
                Arguments.of(Operation.GET_SESSION, 500, RemoteCommunicationException.class),
                Arguments.of(Operation.FINISH_SESSION, 503, RemoteCommunicationException.class),
                Arguments.of(Operation.GET_FACE_IMAGE, 500, RemoteCommunicationException.class));
    }

    @ParameterizedTest
    @EnumSource(Operation.class)
    void dropsCachedTokenOnUnauthorized(final Operation operation) throws Exception {
        server.respond(operation.method, operation.pathFragment, json(401, "{}"));

        assertThatThrownBy(() -> operation.call(tested, SESSION_ID)).isInstanceOf(RemoteCommunicationException.class);
        assertThatThrownBy(() -> operation.call(tested, SESSION_ID)).isInstanceOf(RemoteCommunicationException.class);

        assertThat(server.tokenRequests(operation.accessKey)).hasSize(2);
        final var apiRequests = server.apiRequests();
        assertThat(apiRequests.get(1).getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(operation.accessKey, 2));
    }

    @Test
    void keepsCachedTokenOnOtherErrors() {
        server.respond("GET", "Sessions", json(500, "{}"));

        assertThatThrownBy(() -> tested.getSession(SESSION_ID)).isInstanceOf(RemoteCommunicationException.class);
        assertThatThrownBy(() -> tested.getSession(SESSION_ID)).isInstanceOf(RemoteCommunicationException.class);

        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
            "403, 403, PASSED",
            "200, 403, ROLE_DETECTED",
            "403, 204, ROLE_DETECTED",
            "403, 404, ROLE_DETECTED",
            "405, 403, ROLE_DETECTED",
            "200, 500, ROLE_DETECTED",
            "500, 403, UNVERIFIED",
            "403, 502, UNVERIFIED",
            "429, 403, UNVERIFIED",
            "403, 408, UNVERIFIED",
            "401, 503, UNVERIFIED",
            "401, 401, UNVERIFIED"
    })
    void classifiesSdkTokenRoleCheck(final int metadataStatus, final int deleteStatus, final ReadIdRestApiService.SdkTokenRoleCheckResult expected) throws Exception {
        server.respond("GET", "metadata", status(metadataStatus));
        server.respond("DELETE", "Sessions", status(deleteStatus));

        assertThat(tested.checkSdkTokenRole()).isEqualTo(expected);
    }

    private static String rawPath(final RecordedRequest request) {
        final String path = request.getPath();
        assertThat(path).isNotNull();
        final int queryStart = path.indexOf('?');
        return queryStart < 0 ? path : path.substring(0, queryStart);
    }

    enum Operation {
        GET_SESSION("GET", "Sessions", SERVER_ACCESS_KEY),
        FINISH_SESSION("POST", "/finish", SDK_ACCESS_KEY),
        GET_FACE_IMAGE("GET", "/faceImage/0", SERVER_ACCESS_KEY);

        private final String method;
        private final String pathFragment;
        private final String accessKey;

        Operation(final String method, final String pathFragment, final String accessKey) {
            this.method = method;
            this.pathFragment = pathFragment;
            this.accessKey = accessKey;
        }

        Object call(final ReadIdRestApiService service, final String sessionId) throws Exception {
            return switch (this) {
                case GET_SESSION -> service.getSession(sessionId);
                case FINISH_SESSION -> service.finishSession(sessionId);
                case GET_FACE_IMAGE -> service.getFaceImage(sessionId);
            };
        }
    }
}
