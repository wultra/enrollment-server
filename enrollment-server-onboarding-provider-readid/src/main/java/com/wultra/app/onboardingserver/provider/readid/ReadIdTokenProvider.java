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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static com.wultra.app.onboardingserver.common.logging.StructuredLogging.*;

/**
 * Provider of ReadID OAuth access tokens for one ReadID application (access key).
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
@RequiredArgsConstructor
class ReadIdTokenProvider {

    /**
     * Cached token is renewed when its remaining lifetime is less than this duration.
     */
    static final Duration RENEW_BEFORE_EXPIRY = Duration.ofDays(1);

    /**
     * Token lifetimes longer than this are rejected as invalid.
     */
    static final Duration MAX_EXPIRES_IN = Duration.ofDays(3650);

    private final RestClient restClient;
    private final String accessKey;
    private final Clock clock;

    private ReadIdToken cachedToken;
    private Instant renewAt;
    private Instant expiresAt;

    /**
     * Get the cached token with its remaining lifetime, renewed when missing or within {@link #RENEW_BEFORE_EXPIRY} of its expiry.
     *
     * @return Access token.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    synchronized ReadIdToken getToken() throws RemoteCommunicationException {
        final Instant now = clock.instant();
        if (cachedToken == null || !now.isBefore(renewAt)) {
            cachedToken = newToken();
            expiresAt = now.plus(cachedToken.expiresIn());
            renewAt = expiresAt.minus(RENEW_BEFORE_EXPIRY);
        }
        return new ReadIdToken(cachedToken.value(), Duration.between(now, expiresAt));
    }

    /**
     * Obtain a new token, bypassing the cache.
     *
     * @return New access token.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    ReadIdToken newToken() throws RemoteCommunicationException {
        final MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        queryParams.add("grant_type", "client_credentials");
        final MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
        headers.add("X-Innovalor-Authorization", accessKey);

        final ResponseEntity<TokenResponse> response;
        try {
            response = restClient.post("/oauth/token", null, queryParams, headers, new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            final Integer httpStatus = ReadIdRestApiService.httpStatus(e);
            logger.warn("Token request failed", action("requestToken"), stateFailed(), kv("provider", "readid"), kv("httpStatus", httpStatus));
            throw new RemoteCommunicationException("ReadID token request failed, HTTP status: " + httpStatus, e);
        }

        final TokenResponse body = response == null ? null : response.getBody();
        if (body == null || !StringUtils.hasText(body.accessToken()) || body.expiresIn() == null || body.expiresIn() <= 0
                || body.expiresIn() > MAX_EXPIRES_IN.toSeconds()) {
            logger.warn("Token request failed, invalid response", action("requestToken"), stateFailed(), kv("provider", "readid"));
            throw new RemoteCommunicationException("ReadID token response is invalid");
        }
        logger.debug("Token request succeeded", action("requestToken"), stateSucceeded(), kv("provider", "readid"), kv("expiresIn", body.expiresIn()));
        return new ReadIdToken(body.accessToken(), Duration.ofSeconds(body.expiresIn()));
    }

    /**
     * Drop the cached token.
     */
    synchronized void invalidate() {
        cachedToken = null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") Long expiresIn) {

        @Override
        public String toString() {
            return "TokenResponse[accessToken=***, expiresIn=" + expiresIn + "]";
        }
    }
}
