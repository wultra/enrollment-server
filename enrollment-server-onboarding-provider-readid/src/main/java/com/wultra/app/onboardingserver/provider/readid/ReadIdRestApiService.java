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
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.wultra.app.onboardingserver.common.logging.StructuredLogging.*;

/**
 * Client of the ReadID REST API.
 * <p>
 * Business errors (unknown session, unsupported image) are reported as {@link DocumentVerificationException},
 * communication errors as {@link RemoteCommunicationException}. An HTTP 401 drops the cached access token.
 * The SDK token role check requires HTTP 403 for both probes; an HTTP 401 refreshes the SDK token and repeats the probes once.
 * A failed check distinguishes a proven role (HTTP 2xx or 4xx) from an answer that does not allow the verification
 * (I/O error, timeout, HTTP 401 after the refresh, 408, 429, 5xx).
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
class ReadIdRestApiService {

    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");

    private static final String FINISH_PATH = "/api/v1/sessions/%s/finish";
    private static final String SESSION_PATH = "/odata/v1/ODataServlet/Sessions('%s')";
    private static final String FACE_IMAGE_PATH = "/odata/v1/Streams/%s/faceImage/0";
    private static final String METADATA_PATH = "/odata/v1/ODataServlet/$metadata";

    private static final String SESSION_SELECT = "sessionId,opaqueId,creationDate,finish,sessionType,serverVersion,consolidatedIdentityData,documentContent,nfcSession";

    private static final String SESSION_NOT_FOUND = "ReadID session not found";
    private static final Map<Integer, String> SESSION_REJECTED_STATUSES = Map.of(403, SESSION_NOT_FOUND, 404, SESSION_NOT_FOUND);
    private static final Map<Integer, String> FACE_IMAGE_REJECTED_STATUSES = Map.of(422, "ReadID face image format not supported");

    private static final int ROLE_DENIED_STATUS = 403;
    private static final int UNAUTHENTICATED_STATUS = 401;
    private static final Set<Integer> NOT_ROLE_EVIDENCE_CLIENT_STATUSES = Set.of(UNAUTHENTICATED_STATUS, ROLE_DENIED_STATUS, 408, 429);

    private final RestClient restClient;
    private final ReadIdTokenProvider serverTokenProvider;
    private final ReadIdTokenProvider sdkTokenProvider;

    /**
     * Constructor.
     *
     * @param restClient REST client for ReadID.
     * @param serverTokenProvider Token provider of the ReadID server application.
     * @param sdkTokenProvider Token provider of the ReadID SDK application.
     */
    ReadIdRestApiService(final RestClient restClient, final ReadIdTokenProvider serverTokenProvider, final ReadIdTokenProvider sdkTokenProvider) {
        this.restClient = restClient;
        this.serverTokenProvider = serverTokenProvider;
        this.sdkTokenProvider = sdkTokenProvider;
    }

    /**
     * Finish the ReadID session, using the SDK token.
     *
     * @param sessionId ReadID session ID.
     * @return Raw JSON response, may be {@code null}.
     * @throws DocumentVerificationException In case of invalid or unknown session.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    String finishSession(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final String id = canonicalSessionId(sessionId);
        return execute("finishSession", id, sdkTokenProvider, SESSION_REJECTED_STATUSES, headers ->
                restClient.post(FINISH_PATH.formatted(id), null, null, headers, new ParameterizedTypeReference<String>() {}));
    }

    /**
     * Get the ReadID session data, using the server token.
     *
     * @param sessionId ReadID session ID.
     * @return Raw JSON of the session, may be {@code null}.
     * @throws DocumentVerificationException In case of invalid or unknown session.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    String getSession(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final String id = canonicalSessionId(sessionId);
        final MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();
        queryParams.add("$select", SESSION_SELECT);
        return execute("getSession", id, serverTokenProvider, SESSION_REJECTED_STATUSES, headers ->
                restClient.get(SESSION_PATH.formatted(id), queryParams, headers, new ParameterizedTypeReference<String>() {}));
    }

    /**
     * Get the face image of the ReadID session as JPEG, using the server token.
     *
     * @param sessionId ReadID session ID.
     * @return JPEG image, may be {@code null}.
     * @throws DocumentVerificationException In case of invalid session or unsupported image.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    byte[] getFaceImage(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final String id = canonicalSessionId(sessionId);
        return execute("getFaceImage", id, serverTokenProvider, FACE_IMAGE_REJECTED_STATUSES, headers -> {
            headers.set(HttpHeaders.ACCEPT, MediaType.IMAGE_JPEG_VALUE);
            return restClient.get(FACE_IMAGE_PATH.formatted(id), null, headers, new ParameterizedTypeReference<byte[]>() {});
        });
    }

    /**
     * Check that the SDK token can neither read nor delete session data.
     * <p>
     * The cached SDK token is dropped first, so the probes use a freshly issued token. Both probes must be denied
     * with HTTP 403. If any probe returns HTTP 401 and no probe returns another status, the cached SDK token is
     * dropped again, a new one is obtained and both probes are repeated once with it. The check
     * fails on any other status, on an I/O error, or when HTTP 401 persists after the token refresh.
     *
     * @return {@link SdkTokenRoleCheckResult#PASSED} if the SDK token has no reading and no managing role,
     * {@link SdkTokenRoleCheckResult#ROLE_DETECTED} if a probe shows that the token has a role,
     * {@link SdkTokenRoleCheckResult#UNVERIFIED} if ReadID did not answer in a way that allows the verification.
     * @throws RemoteCommunicationException In case the SDK token cannot be obtained.
     */
    SdkTokenRoleCheckResult checkSdkTokenRole() throws RemoteCommunicationException {
        sdkTokenProvider.invalidate();
        final Integer[] statuses = probeSdkTokenRole(1);
        if (isRoleDenied(statuses)) {
            return SdkTokenRoleCheckResult.PASSED;
        }
        if (!isUnauthenticatedOrRoleDenied(statuses)) {
            return evaluateFailedProbes(statuses);
        }
        logger.info("SDK token rejected as unauthenticated, refreshing the token and repeating the role check",
                action("checkSdkTokenRole"), kv("provider", "readid"), kv("retry", true));
        sdkTokenProvider.invalidate();
        final Integer[] retriedStatuses = probeSdkTokenRole(2);
        return isRoleDenied(retriedStatuses) ? SdkTokenRoleCheckResult.PASSED : evaluateFailedProbes(retriedStatuses);
    }

    private Integer[] probeSdkTokenRole(final int round) throws RemoteCommunicationException {
        final ReadIdToken token = sdkTokenProvider.getToken();
        final Integer metadataStatus = probe(token, headers ->
                restClient.get(METADATA_PATH, null, headers, new ParameterizedTypeReference<String>() {}));
        final Integer deleteStatus = probe(token, headers ->
                restClient.delete(SESSION_PATH.formatted(UUID.randomUUID()), null, headers, new ParameterizedTypeReference<Void>() {}));
        final Integer[] statuses = {metadataStatus, deleteStatus};
        logger.debug("Check SDK token role completed", action("checkSdkTokenRole"), kv("provider", "readid"), kv("round", round),
                kv("metadataHttpStatus", metadataStatus), kv("deleteHttpStatus", deleteStatus), kv("passed", isRoleDenied(statuses)));
        return statuses;
    }

    /**
     * Evaluate probes that were not all denied with HTTP 403.
     *
     * @param statuses HTTP statuses of the probes, an element is {@code null} in case of an I/O error or timeout.
     * @return {@link SdkTokenRoleCheckResult#ROLE_DETECTED} if any probe proves a role, otherwise {@link SdkTokenRoleCheckResult#UNVERIFIED}.
     */
    private static SdkTokenRoleCheckResult evaluateFailedProbes(final Integer[] statuses) {
        return Arrays.stream(statuses).anyMatch(ReadIdRestApiService::isRoleEvidence)
                ? SdkTokenRoleCheckResult.ROLE_DETECTED
                : SdkTokenRoleCheckResult.UNVERIFIED;
    }

    /**
     * Check whether the probe status proves that the token passed the role authorization,
     * i.e. HTTP 2xx or HTTP 4xx other than 401, 403, 408 and 429.
     *
     * @param status HTTP status of the probe, {@code null} in case of an I/O error or timeout.
     * @return {@code true} if the status proves a role.
     */
    private static boolean isRoleEvidence(final Integer status) {
        if (status == null) {
            return false;
        }
        final boolean success = status >= 200 && status < 300;
        final boolean clientError = status >= 400 && status < 500 && !NOT_ROLE_EVIDENCE_CLIENT_STATUSES.contains(status);
        return success || clientError;
    }

    /**
     * Check whether all probes were denied due to a missing role.
     *
     * @param statuses HTTP statuses of the probes, an element is {@code null} in case of an I/O error or timeout.
     * @return {@code true} if all statuses are 403.
     */
    private static boolean isRoleDenied(final Integer[] statuses) {
        return Arrays.stream(statuses).allMatch(status -> status != null && status == ROLE_DENIED_STATUS);
    }

    /**
     * Check whether all probes were rejected either as unauthenticated or due to a missing role.
     *
     * @param statuses HTTP statuses of the probes, an element is {@code null} in case of an I/O error or timeout.
     * @return {@code true} if all statuses are 401 or 403.
     */
    private static boolean isUnauthenticatedOrRoleDenied(final Integer[] statuses) {
        return Arrays.stream(statuses).allMatch(status -> status != null && (status == ROLE_DENIED_STATUS || status == UNAUTHENTICATED_STATUS));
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

    /**
     * Return the HTTP status code of the exception, {@code null} in case of I/O error.
     *
     * @param e REST client exception.
     * @return HTTP status code or {@code null}.
     */
    static Integer httpStatus(final RestClientException e) {
        return e.getStatusCode() == null ? null : e.getStatusCode().value();
    }

    private <T> Integer probe(final ReadIdToken token, final RestCall<T> call) {
        try {
            final ResponseEntity<T> response = call.execute(bearerHeaders(token));
            return response == null ? null : response.getStatusCode().value();
        } catch (RestClientException e) {
            return httpStatus(e);
        }
    }

    private <T> T execute(final String action, final String sessionId, final ReadIdTokenProvider tokenProvider,
                          final Map<Integer, String> rejectedStatuses, final RestCall<T> call)
            throws DocumentVerificationException, RemoteCommunicationException {

        logger.info("ReadID call initiated", action(action), stateInitiated(), kv("provider", "readid"), kv("sessionId", sessionId));
        final MultiValueMap<String, String> headers = bearerHeaders(tokenProvider.getToken());
        try {
            final ResponseEntity<T> response = call.execute(headers);
            logger.info("ReadID call succeeded", action(action), stateSucceeded(), kv("provider", "readid"), kv("sessionId", sessionId));
            return response == null ? null : response.getBody();
        } catch (RestClientException e) {
            final Integer httpStatus = httpStatus(e);
            logger.warn("ReadID call failed", action(action), stateFailed(), kv("provider", "readid"), kv("sessionId", sessionId), kv("httpStatus", httpStatus));
            if (httpStatus != null && rejectedStatuses.containsKey(httpStatus)) {
                throw new DocumentVerificationException(rejectedStatuses.get(httpStatus));
            }
            if (httpStatus != null && httpStatus == 401) {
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

        /**
         * Both probes were denied with HTTP 403, the SDK token has no reading and no managing role.
         */
        PASSED,

        /**
         * A probe proved that the SDK token has a reading or managing role.
         */
        ROLE_DETECTED,

        /**
         * ReadID did not answer as expected or is unavailable, the role could not be verified.
         */
        UNVERIFIED
    }

    @FunctionalInterface
    private interface RestCall<T> {
        ResponseEntity<T> execute(MultiValueMap<String, String> headers) throws RestClientException;
    }
}
