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
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.wultra.app.onboardingserver.common.logging.StructuredLogging.*;

/**
 * Client of the ReadID REST API. HTTP 403/404 of a session call means an unknown session, HTTP 401 drops the cached token.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
@RequiredArgsConstructor
class ReadIdRestApiService {

    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
    private static final String SESSION_PATH = "/odata/v1/ODataServlet/Sessions('%s')";
    private static final String SESSION_SELECT = "sessionId,opaqueId,creationDate,finish,sessionType,serverVersion,consolidatedIdentityData,documentContent,nfcSession";
    private static final Set<Integer> SESSION_NOT_FOUND_STATUSES = Set.of(403, 404);
    private static final Set<Integer> NOT_ROLE_EVIDENCE_STATUSES = Set.of(401, 403, 408, 429);

    private final RestClient restClient;
    private final ReadIdTokenProvider serverTokenProvider;
    private final ReadIdTokenProvider sdkTokenProvider;

    /**
     * Finish the ReadID session with the SDK token.
     *
     * @param sessionId ReadID session ID.
     * @return Raw JSON response.
     * @throws DocumentVerificationException In case of invalid or unknown session.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    String finishSession(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final String id = canonicalSessionId(sessionId);
        return execute("finishSession", id, sdkTokenProvider, headers ->
                restClient.post("/api/v1/sessions/%s/finish".formatted(id), null, null, headers, new ParameterizedTypeReference<String>() {}));
    }

    /**
     * Get the ReadID session data with the server token.
     *
     * @param sessionId ReadID session ID.
     * @return Raw JSON of the session.
     * @throws DocumentVerificationException In case of invalid or unknown session.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    String getSession(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final String id = canonicalSessionId(sessionId);
        final MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        queryParams.add("$select", SESSION_SELECT);
        return execute("getSession", id, serverTokenProvider, headers ->
                restClient.get(SESSION_PATH.formatted(id), queryParams, headers, new ParameterizedTypeReference<String>() {}));
    }

    /**
     * Issue a new SDK token and check that it can neither read ({@code $metadata}) nor delete (random session) session data.
     * Passes only when both probes return HTTP 403; when all probes return 401 or 403, another token is issued and the
     * probes are repeated once. The returned token is the one that was probed.
     *
     * @return Result of the check and the probed token.
     * @throws RemoteCommunicationException In case the SDK token cannot be obtained.
     */
    SdkTokenCheck checkSdkTokenRole() throws RemoteCommunicationException {
        ReadIdToken token = sdkTokenProvider.newToken();
        List<Integer> statuses = probeSdkTokenRole(token);
        if (!allIn(statuses, Set.of(403)) && allIn(statuses, Set.of(401, 403))) {
            logger.info("SDK token unauthenticated, repeating the role check with a new token", action("checkSdkTokenRole"), kv("provider", "readid"));
            token = sdkTokenProvider.newToken();
            statuses = probeSdkTokenRole(token);
        }
        if (allIn(statuses, Set.of(403))) {
            return new SdkTokenCheck(SdkTokenRoleCheckResult.PASSED, token);
        }
        final boolean roleDetected = statuses.stream().anyMatch(ReadIdRestApiService::isRoleEvidence);
        return new SdkTokenCheck(roleDetected ? SdkTokenRoleCheckResult.ROLE_DETECTED : SdkTokenRoleCheckResult.UNVERIFIED, token);
    }

    private List<Integer> probeSdkTokenRole(final ReadIdToken token) {
        final List<Integer> statuses = Arrays.asList(
                probe(token, h -> restClient.get("/odata/v1/ODataServlet/$metadata", null, h, new ParameterizedTypeReference<String>() {})),
                probe(token, h -> restClient.delete(SESSION_PATH.formatted(UUID.randomUUID()), null, h, new ParameterizedTypeReference<Void>() {})));
        logger.debug("SDK token role probed", action("checkSdkTokenRole"), kv("provider", "readid"), kv("httpStatuses", statuses));
        return statuses;
    }

    private static boolean allIn(final List<Integer> statuses, final Set<Integer> expected) {
        return statuses.stream().allMatch(it -> it != null && expected.contains(it));
    }

    /**
     * HTTP 2xx or 4xx (other than 401, 403, 408, 429) proves that the token passed the role authorization.
     */
    private static boolean isRoleEvidence(final Integer status) {
        return status != null && ((status >= 200 && status < 300) || (status >= 400 && status < 500 && !NOT_ROLE_EVIDENCE_STATUSES.contains(status)));
    }

    /**
     * Validate the ReadID session ID and convert it to lower case.
     *
     * @param sessionId ReadID session ID.
     * @return Canonical session ID.
     * @throws DocumentVerificationException In case of invalid session ID.
     */
    static String canonicalSessionId(final String sessionId) throws DocumentVerificationException {
        if (sessionId == null || !SESSION_ID_PATTERN.matcher(sessionId).matches()) {
            throw new DocumentVerificationException("Invalid ReadID session ID");
        }
        return sessionId.toLowerCase(Locale.ROOT);
    }

    static Integer httpStatus(final RestClientException e) {
        return e.getStatusCode() == null ? null : e.getStatusCode().value();
    }

    private static <T> Integer probe(final ReadIdToken token, final RestCall<T> call) {
        try {
            final ResponseEntity<T> response = call.execute(bearerHeaders(token));
            return response == null ? null : response.getStatusCode().value();
        } catch (RestClientException e) {
            return httpStatus(e);
        }
    }

    private <T> T execute(final String action, final String sessionId, final ReadIdTokenProvider tokenProvider, final RestCall<T> call)
            throws DocumentVerificationException, RemoteCommunicationException {
        logger.info("ReadID call initiated", action(action), stateInitiated(), kv("provider", "readid"), kv("sessionId", sessionId));
        try {
            final ResponseEntity<T> response = call.execute(bearerHeaders(tokenProvider.getToken()));
            logger.info("ReadID call succeeded", action(action), stateSucceeded(), kv("provider", "readid"), kv("sessionId", sessionId));
            return response == null ? null : response.getBody();
        } catch (RestClientException e) {
            final Integer httpStatus = httpStatus(e);
            logger.warn("ReadID call failed", action(action), stateFailed(), kv("provider", "readid"), kv("sessionId", sessionId), kv("httpStatus", httpStatus));
            if (httpStatus != null && SESSION_NOT_FOUND_STATUSES.contains(httpStatus)) {
                // the cause is omitted on purpose: it may carry the response body; the status is logged above
                throw new DocumentVerificationException("ReadID session not found");
            }
            if (httpStatus != null && httpStatus == HttpStatus.UNAUTHORIZED.value()) {
                tokenProvider.invalidate();
            }
            throw new RemoteCommunicationException("ReadID call %s failed, HTTP status: %s".formatted(action, httpStatus), e);
        }
    }

    private static MultiValueMap<String, String> bearerHeaders(final ReadIdToken token) {
        final MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + token.value());
        return headers;
    }

    /**
     * Result of the SDK token role check.
     */
    enum SdkTokenRoleCheckResult {
        /** Both probes denied with HTTP 403. */
        PASSED,
        /** A probe proved a reading or managing role. */
        ROLE_DETECTED,
        /** ReadID did not answer in a way that allows the verification. */
        UNVERIFIED
    }

    /**
     * Outcome of the SDK token role check.
     *
     * @param result Result of the check.
     * @param token Token that was probed.
     */
    record SdkTokenCheck(SdkTokenRoleCheckResult result, ReadIdToken token) {
    }

    @FunctionalInterface
    private interface RestCall<T> {
        ResponseEntity<T> execute(MultiValueMap<String, String> headers) throws RestClientException;
    }
}
