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

import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.FakeReadIdServer.SERVER_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.FakeReadIdServer.json;
import static com.wultra.app.onboardingserver.provider.readid.FakeReadIdServer.tokenValue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test for {@link ReadIdTokenProvider}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdTokenProviderTest {

    private FakeReadIdServer server;
    private FakeReadIdServer.MutableClock clock;
    private ReadIdTokenProvider tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new FakeReadIdServer();
        clock = new FakeReadIdServer.MutableClock();
        tested = new ReadIdTokenProvider(server.restClient(), SERVER_ACCESS_KEY, clock);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @Test
    void requestsClientCredentialsTokenWithAccessKeyHeaderAndNoBody() throws Exception {
        final ReadIdToken token = tested.newToken();

        assertThat(token.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(token.expiresIn()).isEqualTo(Duration.ofSeconds(FakeReadIdServer.EXPIRES_IN_SECONDS));

        assertThat(server.requests()).hasSize(1);
        final RecordedRequest request = server.requests().get(0);
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/oauth/token?grant_type=client_credentials");
        assertThat(request.getHeader("X-Innovalor-Authorization")).isEqualTo(SERVER_ACCESS_KEY);
        assertThat(request.getHeader("Authorization")).isNull();
        assertThat(request.getBodySize()).isZero();
    }

    @Test
    void cachesTokenUntilLessThanOneDayOfLifetimeRemains() throws Exception {
        final ReadIdToken first = tested.getToken();
        assertThat(tested.getToken()).isSameAs(first);

        // 7-day token: still cached when exactly 1 day (+1 s) remains
        clock.advance(Duration.ofDays(6).minusSeconds(1));
        assertThat(tested.getToken()).isSameAs(first);
        assertThat(server.requests()).hasSize(1);

        // exactly 1 day remains -> renewed
        clock.advance(Duration.ofSeconds(1));
        final ReadIdToken renewed = tested.getToken();
        assertThat(renewed.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(server.requests()).hasSize(2);

        // the renewed token is cached again for 6 days
        clock.advance(Duration.ofDays(6).minusSeconds(1));
        assertThat(tested.getToken()).isSameAs(renewed);
        assertThat(server.requests()).hasSize(2);
    }

    @ParameterizedTest
    @MethodSource("lifetimesNotLongerThanOneDay")
    void requestsExactlyOneTokenPerCallWhenLifetimeIsNotLongerThanOneDay(final long expiresInSeconds) throws Exception {
        for (int i = 1; i <= 3; i++) {
            server.tokenResponse(SERVER_ACCESS_KEY, i, shortLivedToken(i, expiresInSeconds));
        }

        for (int i = 1; i <= 3; i++) {
            assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, i));
            assertThat(server.requests()).hasSize(i);
        }
    }

    static Stream<Arguments> lifetimesNotLongerThanOneDay() {
        return Stream.of(Arguments.of(1L), Arguments.of(600L), Arguments.of(Duration.ofDays(1).toSeconds()));
    }

    @Test
    void cachesAgainWhenLongLivedTokenFollowsShortLivedOne() throws Exception {
        server.tokenResponse(SERVER_ACCESS_KEY, 1, shortLivedToken(1, 600));

        assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 1));
        final ReadIdToken longLived = tested.getToken();
        assertThat(longLived.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(tested.getToken()).isSameAs(longLived);
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void justOverOneDayLifetimeIsCachedForOneSecond() throws Exception {
        server.tokenResponse(SERVER_ACCESS_KEY, 1, shortLivedToken(1, Duration.ofDays(1).toSeconds() + 1));

        final ReadIdToken first = tested.getToken();
        assertThat(tested.getToken()).isSameAs(first);

        clock.advance(Duration.ofSeconds(1));
        assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(server.requests()).hasSize(2);
    }

    private static MockResponse shortLivedToken(final int number, final long expiresInSeconds) {
        return json(200, "{\"access_token\":\"%s\",\"expires_in\":%d}".formatted(tokenValue(SERVER_ACCESS_KEY, number), expiresInSeconds));
    }

    @Test
    void newTokenBypassesAndKeepsCachedToken() throws Exception {
        final ReadIdToken cached = tested.getToken();

        final ReadIdToken fresh = tested.newToken();

        assertThat(fresh.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(tested.getToken()).isSameAs(cached);
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void invalidateDropsCachedToken() throws Exception {
        final ReadIdToken cached = tested.getToken();

        tested.invalidate();

        assertThat(tested.getToken().value()).isNotEqualTo(cached.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
    }

    @ParameterizedTest
    @MethodSource("invalidTokenResponses")
    void mapsFailedOrInvalidTokenResponseToRemoteCommunicationException(final MockResponse response) {
        server.tokenResponse(response);

        assertThatThrownBy(() -> tested.getToken()).isInstanceOf(RemoteCommunicationException.class);
    }

    static Stream<Arguments> invalidTokenResponses() {
        return Stream.of(
                Arguments.of(json(401, "{}")),
                Arguments.of(json(429, "{}")),
                Arguments.of(json(500, "{}")),
                Arguments.of(json(200, "{}")),
                Arguments.of(json(200, "{\"access_token\":\"\",\"expires_in\":600}")),
                Arguments.of(json(200, "{\"access_token\":\"abc\"}")),
                Arguments.of(json(200, "{\"access_token\":\"abc\",\"expires_in\":0}")));
    }

    @Test
    void mapsIoErrorToRemoteCommunicationExceptionWithoutStatus() throws Exception {
        server.stop();

        assertThatThrownBy(() -> tested.newToken())
                .isInstanceOf(RemoteCommunicationException.class)
                .hasMessageContaining("HTTP status: null");
    }

    @Test
    void doesNotExposeTokenValueInToString() {
        final ReadIdToken token = new ReadIdToken("secret-token-value", Duration.ofSeconds(60));
        final ReadIdTokenProvider.TokenResponse response = new ReadIdTokenProvider.TokenResponse("secret-token-value", 60L);

        assertThat(token.toString()).doesNotContain("secret-token-value").contains("PT1M");
        assertThat(response.toString()).doesNotContain("secret-token-value");
    }
}
