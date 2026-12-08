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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test for {@link ReadIdTokenProvider}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdTokenProviderTest {

    private MockReadIdServer server;
    private MockReadIdServer.MutableClock clock;
    private ReadIdTokenProvider tested;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockReadIdServer();
        clock = new MockReadIdServer.MutableClock();
        tested = new ReadIdTokenProvider(server.restClient(Duration.ofSeconds(5)), SERVER_ACCESS_KEY, clock);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.close();
    }

    @Test
    void requestsClientCredentialsTokenWithAccessKeyHeaderAndNoBody() throws Exception {
        final ReadIdToken token = tested.newToken();

        assertThat(token.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(token.expiresIn()).isEqualTo(Duration.ofSeconds(EXPIRES_IN_SECONDS));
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

        clock.advance(Duration.ofDays(6).minusSeconds(1));
        assertThat(tested.getToken().value()).isEqualTo(first.value());

        clock.advance(Duration.ofSeconds(1));
        final ReadIdToken renewed = tested.getToken();
        assertThat(renewed.value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(tested.getToken().value()).isEqualTo(renewed.value());
        assertThat(server.requests()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 600, 86_400})
    void requestsNewTokenPerCallWhenLifetimeIsNotLongerThanOneDay(final long expiresIn) throws Exception {
        server.tokenResponse(shortLivedToken(1, expiresIn), shortLivedToken(2, expiresIn));

        assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
    }

    @Test
    void newTokenBypassesCacheAndInvalidateDropsIt() throws Exception {
        final ReadIdToken cached = tested.getToken();

        assertThat(tested.newToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 2));
        assertThat(tested.getToken().value()).isEqualTo(cached.value());

        tested.invalidate();
        assertThat(tested.getToken().value()).isEqualTo(tokenValue(SERVER_ACCESS_KEY, 3));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "401 | {}",
            "429 | {}",
            "500 | {}",
            "200 | {}",
            "200 | {\"access_token\":\"\",\"expires_in\":600}",
            "200 | {\"access_token\":\"abc\"}",
            "200 | {\"access_token\":\"abc\",\"expires_in\":0}",
            "200 | {\"access_token\":\"abc\",\"expires_in\":315360001}",
            "200 | {\"access_token\":\"abc\",\"expires_in\":9223372036854775807}"
    })
    void mapsFailedOrInvalidTokenResponseToRemoteCommunicationException(final int status, final String body) {
        server.tokenResponse(json(status, body));

        assertThatThrownBy(() -> tested.getToken()).isInstanceOf(RemoteCommunicationException.class);
    }

    @Test
    void mapsIoErrorToRemoteCommunicationExceptionWithoutStatus() throws Exception {
        server.close();

        assertThatThrownBy(() -> tested.newToken()).isInstanceOf(RemoteCommunicationException.class).hasMessageContaining("HTTP status: null");
    }

    @Test
    void doesNotExposeTokenValueInToString() {
        assertThat(new ReadIdToken("secret-token-value", Duration.ofSeconds(60)).toString()).doesNotContain("secret-token-value").contains("PT1M");
        assertThat(new ReadIdTokenProvider.TokenResponse("secret-token-value", 60L).toString()).doesNotContain("secret-token-value");
    }

    private static MockResponse shortLivedToken(final int number, final long expiresIn) {
        return json(200, """
                {"access_token":"%s","expires_in":%d}""".formatted(tokenValue(SERVER_ACCESS_KEY, number), expiresIn));
    }
}
