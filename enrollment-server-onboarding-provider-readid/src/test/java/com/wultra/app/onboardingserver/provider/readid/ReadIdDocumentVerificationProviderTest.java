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
import com.wultra.app.onboardingserver.common.database.DocumentResultRepository;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.ProcessedDocumentDataRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.retry.RetryPolicy;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.*;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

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

    private MockReadIdServer server;
    private MockReadIdServer.MutableClock clock;
    private ReadIdDocumentVerificationProvider tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockReadIdServer();
        clock = new MockReadIdServer.MutableClock();
        tested = ReadIdDocumentVerificationProvider.builder()
                .sdkTokenProvider(new ReadIdTokenProvider(server.restClient(Duration.ofSeconds(5)), SDK_ACCESS_KEY, clock))
                .sdkBaseUrl(SDK_BASE_URL)
                .restApiService(mock(ReadIdRestApiService.class))
                .sessionEvaluator(new ReadIdSessionEvaluator(clock))
                .extractedDataParser(mock(ReadIdExtractedDataParser.class))
                .documentVerificationRepository(mock(DocumentVerificationRepository.class))
                .documentResultRepository(mock(DocumentResultRepository.class))
                .processedDocumentDataRepository(mock(ProcessedDocumentDataRepository.class))
                .objectMapper(mock(ObjectMapper.class))
                .evaluationSettings(ReadIdEvaluationSettings.builder().build())
                .busyRetryPolicy(RetryPolicy.withDefaults())
                .clock(clock)
                .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @Test
    void returnsCachedSdkTokenWithRemainingLifetime(final CapturedOutput output) throws Exception {
        final VerificationSdkInfo first = tested.initVerificationSdk(ownerId(), ATTRIBUTES);
        clock.advance(Duration.ofDays(2));
        final VerificationSdkInfo second = tested.initVerificationSdk(ownerId(), ATTRIBUTES);

        assertThat(first.getAttributes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "readid-access-token", tokenValue(SDK_ACCESS_KEY, 1),
                "readid-access-token-expires-in", String.valueOf(EXPIRES_IN_SECONDS),
                "readid-base-url", SDK_BASE_URL,
                "readid-opaque-id", PROCESS_ID));
        assertThat(second.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 1))
                .containsEntry("readid-access-token-expires-in", String.valueOf(EXPIRES_IN_SECONDS - Duration.ofDays(2).toSeconds()));
        assertThat(server.tokenRequests(SDK_ACCESS_KEY)).hasSize(1);
        assertThat(server.tokenRequests(SERVER_ACCESS_KEY)).isEmpty();
        assertThat(server.apiRequests()).isEmpty();
        assertThat(output.getAll()).contains("length:" + tokenValue(SDK_ACCESS_KEY, 1).length()).doesNotContain("-tkn-", SDK_ACCESS_KEY);
    }

    @Test
    void renewsSdkTokenOneDayBeforeExpiry() throws Exception {
        tested.initVerificationSdk(ownerId(), ATTRIBUTES);
        clock.advance(Duration.ofSeconds(EXPIRES_IN_SECONDS).minusDays(1));
        final VerificationSdkInfo renewed = tested.initVerificationSdk(ownerId(), ATTRIBUTES);

        assertThat(renewed.getAttributes()).containsEntry("readid-access-token", tokenValue(SDK_ACCESS_KEY, 2));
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

    private static OwnerId ownerId() {
        final OwnerId ownerId = new OwnerId();
        ownerId.setActivationId("a6a2b1e8-0f1c-4b3a-9d7e-5c4b3a2f1e0d");
        ownerId.setUserId("user-1");
        return ownerId;
    }
}
