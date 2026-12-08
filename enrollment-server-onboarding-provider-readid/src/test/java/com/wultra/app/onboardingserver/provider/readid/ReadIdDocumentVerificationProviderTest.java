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

import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.enrollmentserver.model.integration.VerificationSdkInfo;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SDK_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SERVER_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.json;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.status;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.tokenValue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Test for {@link ReadIdDocumentVerificationProvider}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ExtendWith(OutputCaptureExtension.class)
class ReadIdDocumentVerificationProviderTest {

    private static final String SDK_BASE_URL = "https://readid.example/odata/v1/ODataServlet/";
    private static final String PROCESS_ID = "7a1d5c0e-2b4f-4e9a-8c3d-6f0b1e2a3c4d";
    private static final String SESSIONS = "Sessions";
    private static final String ROLE_DETECTED_LOG = "SDK token of the ReadID SDK application has a reading or managing role";
    private static final String ROLE_UNVERIFIED_LOG = "SDK token role of the ReadID SDK application could not be verified, ReadID did not answer as expected or is unavailable";

    private MockReadIdServer server;
    private MockReadIdServer.MutableClock clock;
    private ReadIdTokenProvider sdkTokenProvider;
    private ReadIdDocumentVerificationProvider tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockReadIdServer();
        clock = new MockReadIdServer.MutableClock();
        final var restClient = server.restClient(Duration.ofMillis(500));
        final var serverTokenProvider = new ReadIdTokenProvider(restClient, SERVER_ACCESS_KEY, clock);
        sdkTokenProvider = new ReadIdTokenProvider(restClient, SDK_ACCESS_KEY, clock);
        final var restApiService = new ReadIdRestApiService(restClient, serverTokenProvider, sdkTokenProvider);
        tested = new ReadIdDocumentVerificationProvider(restApiService, sdkTokenProvider, SDK_BASE_URL, clock);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @Test
    void supportsProviderSession() {
        assertThat(tested.supportsProviderSession()).isTrue();
    }

    @Test
    void returnsFreshSdkTokenPerCallWithSessionAttributes() throws Exception {
        respondToRoleProbes(status(403), status(403));

        final VerificationSdkInfo first = tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));
        final VerificationSdkInfo second = tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(first.getAttributes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "readid-access-token", tokenValue(SDK_ACCESS_KEY, 2),
                "readid-access-token-expires-in", String.valueOf(MockReadIdServer.EXPIRES_IN_SECONDS),
                "readid-base-url", SDK_BASE_URL,
                "readid-opaque-id", PROCESS_ID));
        assertThat(second.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 3));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).isEmpty();
    }

    @Test
    void probesSdkTokenRoleWithSdkToken() throws Exception {
        respondToRoleProbes(status(403), status(403));

        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(server.apiRequests())
                .extracting(RecordedRequest::getMethod, it -> it.getHeader("Authorization"))
                .containsExactly(
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)));
        assertThat(server.apiRequests().get(0).getPath()).contains("metadata");
    }

    @ParameterizedTest
    @MethodSource("failingRoleProbes")
    void rejectsSdkTokenThatIsNotDeniedSessionAccess(final MockResponse metadataResponse, final MockResponse deleteResponse) {
        respondToRoleProbes(metadataResponse, deleteResponse);

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(1);
        assertThat(server.apiRequests()).hasSize(2);
    }

    static Stream<Arguments> failingRoleProbes() {
        final MockResponse timeout = new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE);
        return Stream.of(
                Arguments.of(json(200, "{}"), status(401)),
                Arguments.of(status(401), status(404)),
                Arguments.of(status(403), status(204)),
                Arguments.of(status(500), status(401)),
                Arguments.of(status(401), status(500)),
                Arguments.of(status(401), status(503)),
                Arguments.of(status(401), new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)),
                Arguments.of(timeout, status(401)),
                Arguments.of(status(403), timeout));
    }

    @Test
    void dropsCachedSdkTokenBeforeRoleCheck() throws Exception {
        assertThat(sdkTokenProvider.getToken().value()).isEqualTo(tokenValue(SDK_ACCESS_KEY, 1));
        respondToRoleProbes(tokenValue(SDK_ACCESS_KEY, 1), json(200, "{}"), status(204));
        respondToRoleProbes(status(403), status(403));

        final VerificationSdkInfo result = tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(result.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 3));
        assertThat(server.apiRequests())
                .extracting(RecordedRequest::getMethod, it -> it.getHeader("Authorization"))
                .containsExactly(
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 2)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 2)));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
    }

    @Test
    void probesRepeatedRoleCheckWithFreshSdkToken() throws Exception {
        respondToRoleProbes(status(403), status(403));

        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));
        clock.advance(Duration.ofHours(1));
        // token #1 is still within its lifetime and cached; the role check must not reuse it
        assertThat(sdkTokenProvider.getToken().value()).isEqualTo(tokenValue(SDK_ACCESS_KEY, 1));
        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(server.apiRequests())
                .extracting(RecordedRequest::getMethod, it -> it.getHeader("Authorization"))
                .containsExactly(
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)),
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 3)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 3)));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(4);
    }

    @ParameterizedTest
    @MethodSource("unauthenticatedRoleProbes")
    void refreshesUnauthenticatedSdkTokenAndRepeatsRoleCheckOnce(final int metadataStatus, final int deleteStatus) throws Exception {
        respondToRoleProbes(tokenValue(SDK_ACCESS_KEY, 1), status(metadataStatus), status(deleteStatus));
        respondToRoleProbes(status(403), status(403));

        final VerificationSdkInfo result = tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(result.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 3));
        assertThat(server.apiRequests())
                .extracting(RecordedRequest::getMethod, it -> it.getHeader("Authorization"))
                .containsExactly(
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 1)),
                        tuple("GET", "Bearer " + tokenValue(SDK_ACCESS_KEY, 2)),
                        tuple("DELETE", "Bearer " + tokenValue(SDK_ACCESS_KEY, 2)));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
        assertThat(sdkTokenProvider.getToken().value()).isEqualTo(tokenValue(SDK_ACCESS_KEY, 2));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
    }

    static Stream<Arguments> unauthenticatedRoleProbes() {
        return Stream.of(Arguments.of(401, 401), Arguments.of(401, 403), Arguments.of(403, 401));
    }

    @ParameterizedTest
    @MethodSource("failingRoleProbesAfterRefresh")
    void rejectsRefreshedSdkTokenThatIsNotDeniedSessionAccess(final MockResponse metadataResponse, final MockResponse deleteResponse) {
        respondToRoleProbes(tokenValue(SDK_ACCESS_KEY, 1), status(401), status(401));
        respondToRoleProbes(metadataResponse, deleteResponse);

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(2);
        assertThat(server.apiRequests()).hasSize(4);
    }

    static Stream<Arguments> failingRoleProbesAfterRefresh() {
        return Stream.of(
                Arguments.of(json(200, "{}"), status(403)),
                Arguments.of(status(403), status(204)),
                Arguments.of(status(403), status(404)),
                Arguments.of(status(401), status(403)),
                Arguments.of(status(403), new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)));
    }

    @Test
    void rejectsPersistentlyUnauthenticatedSdkTokenAfterSingleRetryWithoutCaching() {
        respondToRoleProbes(status(401), status(401));

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);
        assertThat(server.apiRequests()).hasSize(4);
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(2);

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);
        assertThat(server.apiRequests()).hasSize(8);
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(4);
    }

    @Test
    void failsWhenSdkTokenCannotBeRefreshedAfterUnauthenticatedProbe() {
        respondToRoleProbes(status(401), status(401));
        server.tokenResponse(SDK_ACCESS_KEY, 2, json(500, "{}"));

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(RemoteCommunicationException.class);

        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(2);
        assertThat(server.apiRequests()).hasSize(2);
    }

    @Test
    void cachesPassedRoleCheckForOneHour() throws Exception {
        respondToRoleProbes(status(403), status(403));

        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));
        assertThat(server.apiRequests()).hasSize(2);

        clock.advance(Duration.ofMinutes(59));
        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));
        assertThat(server.apiRequests()).hasSize(2);

        clock.advance(Duration.ofMinutes(1));
        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));
        assertThat(server.apiRequests()).hasSize(4);
    }

    @Test
    void doesNotCacheFailedRoleCheck() throws Exception {
        respondToRoleProbes(json(200, "{}"), status(401));
        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        respondToRoleProbes(status(403), status(403));
        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(server.apiRequests()).hasSize(4);
    }

    @ParameterizedTest
    @MethodSource("missingProcessIdAttributes")
    void rejectsMissingProcessIdWithoutAnyHttpCall(final Map<String, String> initAttributes) {
        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), initAttributes))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(server.requests()).isEmpty();
    }

    static Stream<Arguments> missingProcessIdAttributes() {
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("processId", null);
        return Stream.of(
                Arguments.of((Map<String, String>) null),
                Arguments.of(Map.of()),
                Arguments.of(Map.of("processId", " ")),
                Arguments.of(nullValue),
                Arguments.of(Map.of("opaqueId", PROCESS_ID)));
    }

    @Test
    void doesNotLogTokensOrAccessKeysWhenRefreshingSdkToken(final CapturedOutput output) throws Exception {
        respondToRoleProbes(tokenValue(SDK_ACCESS_KEY, 1), status(401), status(401));
        respondToRoleProbes(status(403), status(403));

        tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID));

        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
        assertThat(output.getAll())
                .contains("Init verification sdk succeeded")
                .contains("length:" + tokenValue(SDK_ACCESS_KEY, 3).length())
                .doesNotContain("-tkn-")
                .doesNotContain(SDK_ACCESS_KEY)
                .doesNotContain(SERVER_ACCESS_KEY);
    }

    @ParameterizedTest
    @MethodSource("roleDetectingProbes")
    void logsDetectedRoleWhenProbeProvesRole(final MockResponse metadataResponse, final MockResponse deleteResponse, final CapturedOutput output) {
        respondToRoleProbes(metadataResponse, deleteResponse);

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(output.getAll())
                .contains(ROLE_DETECTED_LOG)
                .contains("checkSdkTokenRole")
                .doesNotContain(ROLE_UNVERIFIED_LOG);
        assertNoSecretsLogged(output);
    }

    static Stream<Arguments> roleDetectingProbes() {
        return Stream.of(
                Arguments.of(json(200, "{}"), status(403)),
                Arguments.of(status(403), status(204)),
                Arguments.of(status(403), status(404)),
                Arguments.of(json(200, "{}"), status(500)),
                Arguments.of(status(429), status(404)));
    }

    @ParameterizedTest
    @MethodSource("unverifiableProbes")
    void logsUnverifiedRoleWhenReadIdDoesNotAnswerAsExpected(final MockResponse metadataResponse, final MockResponse deleteResponse, final CapturedOutput output) {
        respondToRoleProbes(metadataResponse, deleteResponse);

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(output.getAll())
                .contains(ROLE_UNVERIFIED_LOG)
                .contains("checkSdkTokenRole")
                .doesNotContain(ROLE_DETECTED_LOG);
        assertNoSecretsLogged(output);
    }

    static Stream<Arguments> unverifiableProbes() {
        return Stream.of(
                Arguments.of(status(500), status(403)),
                Arguments.of(status(403), status(503)),
                Arguments.of(status(429), status(403)),
                Arguments.of(status(403), status(408)),
                Arguments.of(status(403), new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)),
                Arguments.of(status(401), status(500)),
                // HTTP 401 persists after the token refresh
                Arguments.of(status(401), status(401)));
    }

    @Test
    void logsUnverifiedRoleWhenRefreshedTokenProbeTimesOut(final CapturedOutput output) {
        respondToRoleProbes(tokenValue(SDK_ACCESS_KEY, 1), status(401), status(401));
        respondToRoleProbes(status(403), new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), Map.of("processId", PROCESS_ID)))
                .isInstanceOf(DocumentVerificationException.class);

        assertThat(output.getAll()).contains(ROLE_UNVERIFIED_LOG).doesNotContain(ROLE_DETECTED_LOG);
        assertNoSecretsLogged(output);
    }

    private static void assertNoSecretsLogged(final CapturedOutput output) {
        assertThat(output.getAll())
                .doesNotContain("-tkn-")
                .doesNotContain(SDK_ACCESS_KEY)
                .doesNotContain(SERVER_ACCESS_KEY);
    }

    private void respondToRoleProbes(final MockResponse metadataResponse, final MockResponse deleteResponse) {
        server.respond("GET", "metadata", metadataResponse);
        server.respond("DELETE", SESSIONS, deleteResponse);
    }

    private void respondToRoleProbes(final String token, final MockResponse metadataResponse, final MockResponse deleteResponse) {
        server.respond("GET", "metadata", token, metadataResponse);
        server.respond("DELETE", SESSIONS, token, deleteResponse);
    }

    private static OwnerId ownerId() {
        final OwnerId ownerId = new OwnerId();
        ownerId.setActivationId("a6a2b1e8-0f1c-4b3a-9d7e-5c4b3a2f1e0d");
        ownerId.setUserId("user-1");
        return ownerId;
    }
}
