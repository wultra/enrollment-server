/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2021 Wultra s.r.o.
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
package com.wultra.app.onboardingserver.provider.iproov;

import com.wultra.app.enrollmentserver.model.enumeration.PresenceCheckStatus;
import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetail;
import com.wultra.app.enrollmentserver.model.integration.PresenceCheckResult;
import com.wultra.app.enrollmentserver.model.integration.SessionInfo;
import com.wultra.app.onboardingserver.api.errorhandling.PresenceCheckException;
import com.wultra.app.onboardingserver.api.provider.PresenceCheckProvider;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.app.onboardingserver.provider.iproov.model.api.*;
import com.wultra.core.rest.client.base.RestClientException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Implementation of the {@link PresenceCheckProvider} with <a href="https://www.iproov.com/">iProov</a>.
 *
 * @author Lukas Lukovsky, lukas.lukovsky@wultra.com
 */
@ConditionalOnProperty(value = "enrollment-server-onboarding.presence-check.provider", havingValue = "iproov")
@Component
@Slf4j
class IProovPresenceCheckProvider implements PresenceCheckProvider {

    /**
     * Session parameter name of the verification token
     */
    private static final String VERIFICATION_TOKEN = "iProovVerificationToken";
    private static final String SELFIE_FILENAME = "person_photo_from_iProov.jpg";

    /**
     * Constant reject reason, diagnostics are provided in {@link PresenceCheckResult#getDetails()}.
     */
    static final String REJECT_REASON = "Rejected by provider";

    private static final String ALREADY_ENROLLED = ClientErrorResponse.ErrorEnum.ALREADY_ENROLLED.getValue();

    private static final String SIGNAL_ANTI_SPOOFING = "anti_spoofing";
    private static final String SIGNAL_MATCHING = "matching";
    private static final String SIGNAL_MULTIPLE_FACES_SINGLE_FACE = "multiple_faces-single_face";
    private static final String SIGNAL_MULTIPLE_FACES_FACE_CONSISTENT = "multiple_faces-face_consistent";

    private final ObjectMapper objectMapper;

    private final IProovRestApiService iProovRestApiService;

    /**
     * Service constructor.
     * @param objectMapper Object mapper.
     * @param iProovRestApiService REST API service for iProov calls.
     */
    @Autowired
    public IProovPresenceCheckProvider(
            @Qualifier("objectMapperIproov")
            ObjectMapper objectMapper,
            IProovRestApiService iProovRestApiService) {
        this.objectMapper = objectMapper;
        this.iProovRestApiService = iProovRestApiService;
    }

    @Override
    public void initPresenceCheck(final OwnerId id, final Image photo) throws PresenceCheckException, RemoteCommunicationException {
        Assert.notNull(photo, "iProov presence check requires trusted photo");
        iProovRestApiService.deleteUserIfAlreadyExists(id);

        final ResponseEntity<String> responseEntityToken = callGenerateEnrolToken(id);

        final String body = responseEntityToken.getBody();
        if (body == null) {
            throw new RemoteCommunicationException("Missing response body when generating an enrol token in iProov, " + id);
        }

        if (body.contains(ALREADY_ENROLLED)) {
            throw new RemoteCommunicationException("User already enrolled into iProov, " + id);
        }

        if (!responseEntityToken.getStatusCode().is2xxSuccessful()) {
            throw new PresenceCheckException(
                    String.format("Failed to generate an enrol token, statusCode=%s, responseBody='%s', %s",
                            responseEntityToken.getStatusCode(), body, id));
        }

        final ClaimResponse claimResponse = parseResponse(body, ClaimResponse.class);
        final String token = claimResponse.getToken();

        final ResponseEntity<String> responseEntityEnrol;
        try {
            responseEntityEnrol = iProovRestApiService.enrolUserImageForToken(token, photo, id);
        } catch (RestClientException e) {
            final HttpStatusCode statusCode = e.getStatusCode();
            final String message = String.format("Failed to enrol a user image to iProov, statusCode=%s, responseBody='%s', %s",
                    statusCode, e.getResponse(), id);
            // iProov rejected the request (e.g. no_face_found), a retry with the same image cannot succeed; rate limiting and timeout is transient
            if (is4xxClientErrorUnableToRetry(statusCode)) {
                throw new PresenceCheckException(message, e);
            }
            throw new RemoteCommunicationException(message, e);
        } catch (Exception e) {
            throw new RemoteCommunicationException("Unexpected error when enrolling a user image to iProov, " + id, e);
        }

        if (responseEntityEnrol.getBody() == null) {
            throw new RemoteCommunicationException("Missing response body when enrolling a user image to iProov, " + id);
        }

        final EnrolResponse enrolResponse = parseResponse(responseEntityEnrol.getBody(), EnrolResponse.class);
        if (!enrolResponse.getSuccess()) {
            throw new PresenceCheckException("Not successful enrol of a user image to iProov, " + id);
        }
    }

    private static boolean is4xxClientErrorUnableToRetry(final HttpStatusCode statusCode) {
        return statusCode != null
                && statusCode.is4xxClientError()
                && statusCode != HttpStatus.TOO_MANY_REQUESTS
                && statusCode != HttpStatus.REQUEST_TIMEOUT;
    }

    @Override
    public TrustedPhotoSource trustedPhotoSource() {
        return TrustedPhotoSource.IMAGE;
    }

    @Override
    public String getExternalUserId(final OwnerId id) {
        return iProovRestApiService.getUserId(id);
    }

    @Override
    public SessionInfo startPresenceCheck(OwnerId id) throws PresenceCheckException, RemoteCommunicationException {
        final ResponseEntity<String> responseEntity;
        try {
            responseEntity = iProovRestApiService.generateVerificationToken(id);
        } catch (RestClientException e) {
            throw new RemoteCommunicationException(
                    String.format("Failed to generate a verification token, statusCode=%s, responseBody='%s', %s",
                            e.getStatusCode(), e.getResponse(), id),
                    e);
        } catch (Exception e) {
            throw new RemoteCommunicationException("Unexpected error when generating a verification token in iProov, " + id, e);
        }

        if (responseEntity.getBody() == null) {
            throw new RemoteCommunicationException("Missing response body when generating a verification token in iProov, " + id);
        }

        final ClaimResponse claimResponse = parseResponse(responseEntity.getBody(), ClaimResponse.class);
        final String token = claimResponse.getToken();

        final SessionInfo sessionInfo = new SessionInfo();
        sessionInfo.getSessionAttributes().put(VERIFICATION_TOKEN, token);

        return sessionInfo;
    }

    @Override
    public PresenceCheckResult getResult(OwnerId id, SessionInfo sessionInfo) throws PresenceCheckException, RemoteCommunicationException {
        final String token = (String) sessionInfo.getSessionAttributes().get(VERIFICATION_TOKEN);
        if (StringUtils.isBlank(token)) {
            throw new PresenceCheckException("Missing a token value for verification validation in iProov, " + id);
        }

        final ResponseEntity<String> responseEntity;
        try {
            responseEntity = iProovRestApiService.validateVerification(id, token);
        } catch (RestClientException e) {
            // the response body is deliberately not logged nor propagated, it may contain diagnostics of the transaction
            logger.warn("Failed REST call to validate a verification in iProov, statusCode={}, {}", e.getStatusCode(), id);
            final PresenceCheckResult result = new PresenceCheckResult();
            final StringBuilder errorDetail = new StringBuilder("Failed REST call to validate a verification in iProov, statusCode=")
                    .append(e.getStatusCode());
            if (e.getStatusCode() == HttpStatus.BAD_REQUEST) {
                final ClientErrorResponse clientErrorResponse = parseResponse(e.getResponse(), ClientErrorResponse.class);
                if (clientErrorResponse.getError() != null) {
                    errorDetail.append(", error=").append(clientErrorResponse.getError().getValue());
                }
                if (clientErrorResponse.getError() == ClientErrorResponse.ErrorEnum.INVALID_TOKEN) {
                    logger.warn("Invalid iProov token - reused token or validation called before verification, {}", id);
                }
            }
            result.setStatus(PresenceCheckStatus.FAILED);
            result.setErrorDetail(errorDetail.toString());
            return result;
        } catch (Exception e) {
            throw new RemoteCommunicationException("Unexpected error when validating a verification in iProov, " + id, e);
        }

        if (responseEntity == null || responseEntity.getBody() == null) {
            throw new RemoteCommunicationException("Missing response body when validating a verification in iProov, " + id);
        }

        final ClaimValidateResponse response = parseResponse(responseEntity.getBody(), ClaimValidateResponse.class);
        return convert(response, id);
    }

    private static PresenceCheckResult convert(final ClaimValidateResponse source, final OwnerId id) throws PresenceCheckException {
        final PresenceCheckResult target = new PresenceCheckResult();

        if (source.getPassed() == null) {
            throw new PresenceCheckException("Missing the passed attribute in the iProov validate response, " + id);
        }

        if (source.getPassed()) {
            target.setStatus(PresenceCheckStatus.ACCEPTED);
        } else {
            target.setStatus(PresenceCheckStatus.REJECTED);
            target.setRejectReason(REJECT_REASON);
            target.setDetails(convertDetails(source));
        }

        if (ifFrameAvailable(source)) {
            logger.debug("Parsing frame image {}", id);
            target.setPhoto(parseImage(source.getFrame()));
        } else {
            logger.info("Frame is not available, {}", id);
        }

        return target;
    }

    @Override
    public void cleanupIdentityData(final OwnerId id, final SessionInfo sessionInfo) {
        // https://docs.iproov.com/docs/Content/ImplementationGuide/security/data-retention.htm
        logger.info("No data deleted, retention policy left to iProov server, {}", id);
    }

    private ResponseEntity<String> callGenerateEnrolToken(OwnerId id) throws RemoteCommunicationException {
        try {
            return iProovRestApiService.generateEnrolToken(id);
        } catch (RestClientException e) {
            if (e.getStatusCode().is4xxClientError()) {
                return new ResponseEntity<>(e.getResponse(), e.getStatusCode());
            } else {
                throw new RemoteCommunicationException("Failed REST call to generate an enrol token in iProov, " + id, e);
            }
        } catch (Exception e) {
            throw new RemoteCommunicationException("Unexpected error when generating an enrol token in iProov, " + id, e);
        }
    }

    // signals not reported by iProov are not failures, only the explicitly failed ones are listed
    private static List<PresenceCheckDetail> convertDetails(final ClaimValidateResponse source) {
        final var signals = source.getSignals();
        final var multipleFaces = value(signals, ClaimValidateResponseSignals::getMultipleFaces);

        final Stream<PresenceCheckDetail> failedSignals = Stream.of(
                        failedSignal(
                                SIGNAL_ANTI_SPOOFING,
                                value(value(signals, ClaimValidateResponseSignals::getAntiSpoofing), ClaimValidateResponseSignalsAntiSpoofing::getPassed)),
                        failedSignal(
                                SIGNAL_MATCHING,
                                value(value(signals, ClaimValidateResponseSignals::getMatching), ClaimValidateResponseSignalsMatching::getPassed)),
                        failedSignal(
                                SIGNAL_MULTIPLE_FACES_SINGLE_FACE,
                                value(value(multipleFaces, ClaimValidateResponseSignalsMultipleFaces::getSingleFace), ClaimValidateResponseSignalsMultipleFacesSingleFace::getFound)),
                        failedSignal(
                                SIGNAL_MULTIPLE_FACES_FACE_CONSISTENT,
                                value(value(multipleFaces, ClaimValidateResponseSignalsMultipleFaces::getFaceConsistent), ClaimValidateResponseSignalsMultipleFacesFaceConsistent::getPassed)))
                .flatMap(Optional::stream);

        return Stream.of(
                        values(source.getFailCategories(), ClaimValidateResponse.FailCategoriesEnum::getValue).stream().map(PresenceCheckDetail::failCategory),
                        values(source.getFeedbackCodes(), ClaimValidateResponse.FeedbackCodesEnum::getValue).stream().map(PresenceCheckDetail::feedbackCode),
                        failedSignals)
                .flatMap(Function.identity())
                .toList();
    }

    private static Optional<PresenceCheckDetail> failedSignal(final String name, final Boolean passed) {
        return Boolean.FALSE.equals(passed) ? Optional.of(PresenceCheckDetail.failedSignal(name)) : Optional.empty();
    }

    // null items mean a processing fault (or an unknown value mapped to null), they are skipped
    private static <E> List<String> values(final List<E> source, final Function<E, String> getter) {
        if (source == null) {
            return List.of();
        }
        return source.stream()
                .filter(Objects::nonNull)
                .map(getter)
                .toList();
    }

    private static <E, T> T value(final E source, final Function<E, T> getter) {
        return source == null ? null : getter.apply(source);
    }

    private <T> T parseResponse(String body, Class<T> cls) throws PresenceCheckException {
        try {
            return objectMapper.readValue(body, cls);
        } catch (JacksonException e) {
            // neither the body nor the cause is propagated, they may contain diagnostics of the transaction
            throw new PresenceCheckException(String.format("Unable to parse JSON response to %s, %s", cls.getSimpleName(), e.getClass().getSimpleName()));
        }
    }

    private static boolean ifFrameAvailable(final ClaimValidateResponse response) {
        return Boolean.parseBoolean(response.getFrameAvailable()) && response.getFrame() != null;
    }

    private static Image parseImage(final String frame) {
        final String frameJpeg = unescapeSlashes(frame);
        final byte[] photoData = Base64.getDecoder().decode(frameJpeg);

        return Image.builder()
                .data(photoData)
                .filename(SELFIE_FILENAME)
                .build();
    }

    private static String unescapeSlashes(final String value) {
        return value.replace("\\", "");
    }
}
