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
 * <p>
 * The cached token is renewed when its remaining lifetime is less than {@link #RENEW_BEFORE_EXPIRY} (1 day).
 * ReadID issues tokens with a fixed lifetime of 7 days, so a cached token is used for about 6 days.
 * <p>
 * A token with a lifetime of at most 1 day is already due for renewal when issued, so every
 * {@link #getToken()} call requests exactly one new token (no retry, no loop). This is logged once as a warning.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
class ReadIdTokenProvider {

    private static final String TOKEN_PATH = "/oauth/token";
    private static final String ACCESS_KEY_HEADER = "X-Innovalor-Authorization";

    /**
     * Cached token is renewed when its remaining lifetime is less than this duration.
     */
    static final Duration RENEW_BEFORE_EXPIRY = Duration.ofDays(1);

    private final RestClient restClient;
    private final String accessKey;
    private final Clock clock;

    private ReadIdToken cachedToken;
    private Instant renewAt;
    private boolean shortLifetimeWarned;

    /**
     * Constructor.
     *
     * @param restClient REST client for ReadID.
     * @param accessKey Access key of the ReadID application.
     * @param clock Clock.
     */
    ReadIdTokenProvider(final RestClient restClient, final String accessKey, final Clock clock) {
        this.restClient = restClient;
        this.accessKey = accessKey;
        this.clock = clock;
    }

    /**
     * Get a cached access token, obtain a new one when missing or when its remaining lifetime is less than
     * {@link #RENEW_BEFORE_EXPIRY}.
     *
     * @return Access token.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    synchronized ReadIdToken getToken() throws RemoteCommunicationException {
        final Instant now = clock.instant();
        if (cachedToken == null || !now.isBefore(renewAt)) {
            final ReadIdToken token = newToken();
            cachedToken = token;
            renewAt = now.plus(token.expiresIn()).minus(RENEW_BEFORE_EXPIRY);
            if (!renewAt.isAfter(now) && !shortLifetimeWarned) {
                shortLifetimeWarned = true;
                logger.warn("Token lifetime is not longer than the renewal margin, a new token is requested on each use",
                        action("requestToken"), kv("provider", "readid"), kv("expiresIn", token.expiresIn().toSeconds()),
                        kv("renewBeforeExpiry", RENEW_BEFORE_EXPIRY.toSeconds()));
            }
        }
        return cachedToken;
    }

    /**
     * Obtain a new access token without using or changing the cache.
     *
     * @return New access token.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    ReadIdToken newToken() throws RemoteCommunicationException {
        final MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        queryParams.add("grant_type", "client_credentials");
        final MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
        headers.add(ACCESS_KEY_HEADER, accessKey);

        final ResponseEntity<TokenResponse> response;
        try {
            response = restClient.post(TOKEN_PATH, null, queryParams, headers, new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            final Integer httpStatus = ReadIdRestApiService.httpStatus(e);
            logger.warn("Token request failed", action("requestToken"), stateFailed(), kv("provider", "readid"), kv("httpStatus", httpStatus));
            throw new RemoteCommunicationException("ReadID token request failed, HTTP status: " + httpStatus, e);
        }

        final TokenResponse body = response == null ? null : response.getBody();
        if (body == null || !StringUtils.hasText(body.accessToken()) || body.expiresIn() == null || body.expiresIn() <= 0) {
            logger.warn("Token request failed, invalid response", action("requestToken"), stateFailed(), kv("provider", "readid"));
            throw new RemoteCommunicationException("ReadID token response is invalid");
        }
        logger.debug("Token request succeeded", action("requestToken"), stateSucceeded(), kv("provider", "readid"), kv("expiresIn", body.expiresIn()));
        return new ReadIdToken(body.accessToken(), Duration.ofSeconds(body.expiresIn()));
    }

    /**
     * Drop the cached access token.
     */
    synchronized void invalidate() {
        cachedToken = null;
        renewAt = null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") Long expiresIn) {

        @Override
        public String toString() {
            return "TokenResponse[accessToken=***, expiresIn=" + expiresIn + "]";
        }
    }
}
