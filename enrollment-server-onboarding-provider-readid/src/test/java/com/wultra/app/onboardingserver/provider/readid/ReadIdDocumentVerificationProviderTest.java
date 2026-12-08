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
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test for {@link ReadIdDocumentVerificationProvider}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ExtendWith(OutputCaptureExtension.class)
class ReadIdDocumentVerificationProviderTest {

    private static final String SDK_BASE_URL = "https://readid.example/odata/v1/ODataServlet/";
    private static final String PROCESS_ID = "7a1d5c0e-2b4f-4e9a-8c3d-6f0b1e2a3c4d";
    private static final Map<String, String> ATTRIBUTES = Map.of("processId", PROCESS_ID);
    private static final Map<String, String> LOGS = Map.of(
            "ROLE", "SDK token of the ReadID SDK application has a reading or managing role, check the ReadID application roles and access keys",
            "UNVERIFIED", "SDK token role of the ReadID SDK application could not be verified, ReadID did not answer as expected or is unavailable");
    private static final int DISCONNECT = -1;

    private MockReadIdServer server;
    private MockReadIdServer.MutableClock clock;
    private ReadIdTokenProvider sdkTokenProvider;
    private ReadIdDocumentVerificationProvider tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockReadIdServer();
        clock = new MockReadIdServer.MutableClock();
        final var restClient = server.restClient(Duration.ofSeconds(5));
        sdkTokenProvider = new ReadIdTokenProvider(restClient, SDK_ACCESS_KEY, clock);
        final var restApiService = new ReadIdRestApiService(restClient, new ReadIdTokenProvider(restClient, SERVER_ACCESS_KEY, clock), sdkTokenProvider);
        tested = new ReadIdDocumentVerificationProvider(restApiService, sdkTokenProvider, SDK_BASE_URL, clock);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @Test
    void returnsFreshSdkTokenAndProbesRoleWithSdkToken() throws Exception {
        respondToProbes(403, 403);

        final VerificationSdkInfo first = tested.initVerificationSdk(ownerId(), ATTRIBUTES);
        final VerificationSdkInfo second = tested.initVerificationSdk(ownerId(), ATTRIBUTES);

        assertThat(first.getAttributes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "readid-access-token", tokenValue(SDK_ACCESS_KEY, 2),
                "readid-access-token-expires-in", String.valueOf(EXPIRES_IN_SECONDS),
                "readid-base-url", SDK_BASE_URL,
                "readid-opaque-id", PROCESS_ID));
        assertThat(second.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 3));
        assertThat(server.apiRequests().get(0).getPath()).startsWith("/odata/v1/ODataServlet/").contains("metadata");
        assertThat(server.apiRequests().get(1).getMethod()).isEqualTo("DELETE");
        assertProbeTokens(1, 1);
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).isEmpty();
    }

    @Test
    void cachesPassedRoleCheckForOneHourAndProbesWithFreshToken() throws Exception {
        respondToProbes(403, 403);
        assertThat(sdkTokenProvider.getToken().value()).isEqualTo(tokenValue(SDK_ACCESS_KEY, 1));

        tested.initVerificationSdk(ownerId(), ATTRIBUTES);
        clock.advance(Duration.ofMinutes(59));
        tested.initVerificationSdk(ownerId(), ATTRIBUTES);
        clock.advance(Duration.ofMinutes(1));
        tested.initVerificationSdk(ownerId(), ATTRIBUTES);

        assertProbeTokens(2, 2, 5, 5);
    }

    @ParameterizedTest
    @CsvSource({
            "200, 403,   ,    , ROLE",
            "403, 204,   ,    , ROLE",
            "403, 404,   ,    , ROLE",
            "405, 403,   ,    , ROLE",
            "200, 500,   ,    , ROLE",
            "429, 404,   ,    , ROLE",
            "200, 401,   ,    , ROLE",
            "500, 403,   ,    , UNVERIFIED",
            "403, 503,   ,    , UNVERIFIED",
            "429, 403,   ,    , UNVERIFIED",
            "403, 408,   ,    , UNVERIFIED",
            "403,  -1,   ,    , UNVERIFIED",
            " -1, 401,   ,    , UNVERIFIED",
            "401, 500,   ,    , UNVERIFIED",
            "401, 401, 200, 403, ROLE",
            "401, 403, 403, 204, ROLE",
            "403, 401, 403, 404, ROLE",
            "401, 401, 401, 403, UNVERIFIED",
            "401, 401, 401, 401, UNVERIFIED",
            "401, 401, 403,  -1, UNVERIFIED"
    })
    void rejectsSdkTokenRoleWithoutCachingFailure(final int metadata, final int delete, final Integer retriedMetadata, final Integer retriedDelete,
                                                  final String expectedLog, final CapturedOutput output) throws Exception {
        final boolean retried = retriedMetadata != null;
        server.respond("GET", "metadata", response(metadata), response(retried ? retriedMetadata : metadata));
        server.respond("DELETE", "Sessions", response(delete), response(retried ? retriedDelete : delete));

        final boolean roleDetected = expectedLog.equals("ROLE");
        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), ATTRIBUTES))
                .isInstanceOf(roleDetected ? DocumentVerificationException.class : RemoteCommunicationException.class)
                .hasMessage(roleDetected ? "ReadID SDK token role check failed" : "ReadID SDK token role could not be verified");

        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(retried ? 2 : 1);
        assertThat(server.apiRequests()).hasSize(retried ? 4 : 2);
        final String otherLog = LOGS.get(roleDetected ? "UNVERIFIED" : "ROLE");
        assertThat(output.getAll()).contains(LOGS.get(expectedLog)).doesNotContain(otherLog);
        assertNoSecretsLogged(output);

        respondToProbes(403, 403);
        tested.initVerificationSdk(ownerId(), ATTRIBUTES);
    }

    @ParameterizedTest
    @CsvSource({"401, 401", "401, 403", "403, 401"})
    void refreshesUnauthenticatedSdkTokenAndRepeatsRoleCheckOnce(final int metadata, final int delete, final CapturedOutput output) throws Exception {
        server.respond("GET", "metadata", status(metadata), status(403));
        server.respond("DELETE", "Sessions", status(delete), status(403));

        final VerificationSdkInfo result = tested.initVerificationSdk(ownerId(), ATTRIBUTES);

        assertThat(result.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 3));
        assertProbeTokens(1, 1, 2, 2);
        assertThat(sdkTokenProvider.getToken().value()).isEqualTo(tokenValue(SDK_ACCESS_KEY, 2));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(3);
        assertThat(output.getAll()).contains("length:" + tokenValue(SDK_ACCESS_KEY, 3).length());
        assertNoSecretsLogged(output);
    }

    @Test
    void failsWhenSdkTokenCannotBeRefreshed() {
        respondToProbes(401, 401);
        server.tokenResponse(json(200, """
                {"access_token":"sdk-tkn-1-c41d","expires_in":600}"""), status(500));

        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), ATTRIBUTES)).isInstanceOf(RemoteCommunicationException.class);
        assertThat(server.apiRequests()).hasSize(2);
    }

    @Test
    void runsRoleCheckOnceForConcurrentCalls() throws Exception {
        server.respond("GET", "metadata", status(403).setBodyDelay(200, TimeUnit.MILLISECONDS));
        server.respond("DELETE", "Sessions", status(403));

        final ExecutorService executor = Executors.newFixedThreadPool(4);
        final List<Future<VerificationSdkInfo>> results = executor.invokeAll(
                Collections.nCopies(4, () -> tested.initVerificationSdk(ownerId(), ATTRIBUTES)));
        executor.shutdown();
        for (final Future<VerificationSdkInfo> result : results) {
            assertThat(result.get().getAttributes()).containsKey("readid-access-token");
        }
        assertThat(server.apiRequests()).hasSize(2);
    }

    @Test
    void cleanupDocumentsIsNoOpAndSelfieIsNotStored() {
        tested.cleanupDocuments(ownerId(), List.of("upload-1"));

        assertThat(tested.shouldStoreSelfie()).isFalse();
        assertThat(server.requests()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("missingProcessIdAttributes")
    void rejectsMissingProcessIdWithoutAnyHttpCall(final Map<String, String> initAttributes) {
        assertThatThrownBy(() -> tested.initVerificationSdk(ownerId(), initAttributes)).isInstanceOf(DocumentVerificationException.class);
        assertThat(server.requests()).isEmpty();
    }

    static Stream<Arguments> missingProcessIdAttributes() {
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("processId", null);
        return Stream.of(Arguments.of((Map<String, String>) null), Arguments.of(Map.of()), Arguments.of(Map.of("processId", " ")), Arguments.of(nullValue));
    }

    private void respondToProbes(final int metadata, final int delete) {
        server.respond("GET", "metadata", status(metadata));
        server.respond("DELETE", "Sessions", status(delete));
    }

    private static MockResponse response(final int status) {
        return status == DISCONNECT ? new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) : status(status);
    }

    private void assertProbeTokens(final int... tokenNumbers) {
        assertThat(server.apiRequests()).extracting(it -> it.getHeader("Authorization"))
                .containsExactly(Arrays.stream(tokenNumbers).mapToObj(n -> "Bearer " + tokenValue(SDK_ACCESS_KEY, n)).toArray(String[]::new));
    }

    private static void assertNoSecretsLogged(final CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain("-tkn-", SDK_ACCESS_KEY, SERVER_ACCESS_KEY);
    }

    private static OwnerId ownerId() {
        final OwnerId ownerId = new OwnerId();
        ownerId.setActivationId("a6a2b1e8-0f1c-4b3a-9d7e-5c4b3a2f1e0d");
        ownerId.setUserId("user-1");
        return ownerId;
    }
}
