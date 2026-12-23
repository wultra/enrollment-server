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

import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.onboardingserver.provider.readid.ReadIdEvaluation.FailedCheck;
import lombok.AllArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Evaluates a ReadID session and decides whether the chip data can be trusted and accepted.
 * Unknown or missing values never pass a check.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@AllArgsConstructor
public class ReadIdSessionEvaluator {

    static final String SESSION_NOT_FINISHED = "SESSION_NOT_FINISHED";
    static final String SESSION_ID_MISMATCH = "SESSION_ID_MISMATCH";
    static final String OPAQUE_ID_MISMATCH = "OPAQUE_ID_MISMATCH";
    static final String SESSION_TOO_OLD = "SESSION_TOO_OLD";
    static final String INVALID_SESSION_DATE = "INVALID_SESSION_DATE";
    static final String UNSUPPORTED_SESSION = "UNSUPPORTED_SESSION";
    static final String PASSIVE_AUTHENTICATION_FAILED = "PASSIVE_AUTHENTICATION_FAILED";
    static final String CLONE_DETECTION_FAILED = "CLONE_DETECTION_FAILED";
    static final String INVALID_SESSION_DATA = "INVALID_SESSION_DATA";
    static final String DOCUMENT_TYPE_MISMATCH = "DOCUMENT_TYPE_MISMATCH";
    static final String UNSUPPORTED_DOCUMENT = "UNSUPPORTED_DOCUMENT";
    static final String DOCUMENT_EXPIRED = "DOCUMENT_EXPIRED";
    static final String DOCUMENT_EXPIRY_INVALID = "DOCUMENT_EXPIRY_INVALID";
    static final String ISSUING_COUNTRY_DENIED = "ISSUING_COUNTRY_DENIED";
    static final String FACE_IMAGE_MISSING = "FACE_IMAGE_MISSING";
    static final String FACE_IMAGE_POINTER = "/documentContent/faceImages/0";

    private static final Pattern MRZ_DOCUMENT_CODE = Pattern.compile("[A-Za-z][A-Za-z<]?");
    private static final String DONE = "DONE";
    private static final String STANDARD = "STANDARD";
    private static final String ICAO_MRTD = "ICAO_MRTD";
    private static final String SUCCEEDED = "SUCCEEDED";
    private static final String CHIP = "CHIP";
    private static final String PRESENT_SUCCEEDED = "PRESENT_SUCCEEDED";
    private static final String PRESENT_FAILED = "PRESENT_FAILED";
    private static final Set<String> KNOWN_STATUSES = Set.of("NOT_PRESENT", "PRESENT_NOT_CHECKED", PRESENT_SUCCEEDED, PRESENT_FAILED, "UNKNOWN");
    private static final String VERIFICATION = "/nfcSession/verificationStatus/";
    private static final String CONSOLIDATED = "/consolidatedIdentityData/";
    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(2);

    private final Clock clock;

    /**
     * Runs all checks and collects the failures.
     *
     * @param request evaluation request
     * @return evaluation
     */
    public ReadIdEvaluation evaluate(final ReadIdEvaluationRequest request) {
        final ReadIdSessionView session = request.session();
        final String requestedSessionId = request.requestedSessionId();
        final String processId = request.processId();
        final DocumentType requestedType = request.requestedType();
        final ReadIdEvaluationSettings settings = request.settings();
        final List<FailedCheck> failures = new ArrayList<>();
        final boolean sessionIdMismatch = requestedSessionId == null || !requestedSessionId.equals(session.sessionId());
        final boolean opaqueIdMismatch = processId == null || !processId.equals(session.text("/opaqueId"));
        if (sessionIdMismatch) {
            fail(failures, SESSION_ID_MISMATCH, "Session ID does not match");
        }
        if (opaqueIdMismatch) {
            fail(failures, OPAQUE_ID_MISMATCH, "Opaque ID does not match the process");
        }
        final boolean foreign = sessionIdMismatch || opaqueIdMismatch;
        if (!DONE.equals(session.text("/finish"))) {
            if (!foreign) {
                fail(failures, SESSION_NOT_FINISHED, "Session is not finished");
            }
            return ReadIdEvaluation.builder()
                    .accepted(false)
                    .retryable(!foreign)
                    .foreign(foreign)
                    .failedChecks(List.copyOf(failures))
                    .build();
        }

        checkAge(session, settings, failures);
        checkSessionType(session, failures);
        checkPassiveAuthentication(session, settings, failures);
        checkCloneDetection(session, settings, failures);
        checkDocumentType(session, requestedType, settings, failures);
        checkExpiry(session, failures);
        checkIssuingCountry(session, settings, failures);
        // the first face image is the one downloaded for the presence check
        if (!isFaceImage(session.node(FACE_IMAGE_POINTER))) {
            fail(failures, FACE_IMAGE_MISSING, "Face image is missing");
        }
        return ReadIdEvaluation.builder()
                .accepted(failures.isEmpty())
                .retryable(false)
                .foreign(foreign)
                .failedChecks(List.copyOf(failures))
                .build();
    }

    private static boolean isFaceImage(final JsonNode image) {
        return image != null
                && image.path("mimeType").isString() && StringUtils.hasText(image.path("mimeType").asString())
                && image.path("width").isInt() && image.path("width").intValue() > 0
                && image.path("height").isInt() && image.path("height").intValue() > 0
                && image.path("sha256Sum").isString() && StringUtils.hasText(image.path("sha256Sum").asString());
    }

    private void checkAge(final ReadIdSessionView session, final ReadIdEvaluationSettings settings, final List<FailedCheck> failures) {
        final Instant created = session.instant("/creationDate");
        if (created == null) {
            fail(failures, INVALID_SESSION_DATE, "Session creation date is missing or invalid");
            return;
        }
        final Instant now = clock.instant();
        if (created.isAfter(now.plus(MAX_FUTURE_SKEW))) {
            fail(failures, INVALID_SESSION_DATE, "Session creation date is in the future");
        } else if (settings.maxSessionAge() != null && created.isBefore(now.minus(settings.maxSessionAge()))) {
            fail(failures, SESSION_TOO_OLD, "Session is too old");
        }
    }

    private static void checkSessionType(final ReadIdSessionView session, final List<FailedCheck> failures) {
        if (!STANDARD.equals(session.text("/sessionType"))
                || !ICAO_MRTD.equals(session.text("/nfcSession/documentType"))
                || !"#nl.innovalor.mrtd.model.ICAODocumentContent".equals(session.text("/documentContent/@odata.type"))) {
            fail(failures, UNSUPPORTED_SESSION, "Unsupported session type");
        }
    }

    private static void checkPassiveAuthentication(final ReadIdSessionView session, final ReadIdEvaluationSettings settings,
                                                   final List<FailedCheck> failures) {
        if (!SUCCEEDED.equals(session.text(CONSOLIDATED + "chipVerification"))
                || !CHIP.equals(session.text(CONSOLIDATED + "chipVerificationSource"))) {
            fail(failures, PASSIVE_AUTHENTICATION_FAILED, "Chip verification did not succeed");
        }
        for (final String step : List.of("HT", "DS", "CS")) {
            if (!PRESENT_SUCCEEDED.equals(session.text(VERIFICATION + step))) {
                fail(failures, PASSIVE_AUTHENTICATION_FAILED, step + " verification did not succeed");
            }
        }

        final Set<Integer> read = session.readDatagroups();
        for (final int datagroup : List.of(1, 2)) {
            if (!read.contains(datagroup)) {
                fail(failures, PASSIVE_AUTHENTICATION_FAILED, "Data group " + datagroup + " was not read");
            }
        }
        if (relyOnActiveAuthentication(session) && !read.contains(15)) {
            fail(failures, PASSIVE_AUTHENTICATION_FAILED, "Data group 15 was not read");
        } else if (relyOnChipAuthentication(session, settings) && !read.contains(14)) {
            fail(failures, PASSIVE_AUTHENTICATION_FAILED, "Data group 14 was not read");
        }
        final var hashMatches = session.hashMatches();
        for (final int datagroup : read) {
            if (!Boolean.TRUE.equals(hashMatches.get(datagroup))) {
                fail(failures, PASSIVE_AUTHENTICATION_FAILED, "Hash of a read data group is missing or does not match");
            }
        }
    }

    private static boolean relyOnActiveAuthentication(final ReadIdSessionView session) {
        return PRESENT_SUCCEEDED.equals(session.text(VERIFICATION + "AA"));
    }

    private static boolean relyOnChipAuthentication(final ReadIdSessionView session, final ReadIdEvaluationSettings settings) {
        return !relyOnActiveAuthentication(session) && settings.acceptChipAuthenticationOnly()
                && PRESENT_SUCCEEDED.equals(session.text(VERIFICATION + "EACCA"));
    }

    private static void checkCloneDetection(final ReadIdSessionView session, final ReadIdEvaluationSettings settings,
                                            final List<FailedCheck> failures) {
        if (!SUCCEEDED.equals(session.text(CONSOLIDATED + "chipCloneDetection"))
                || !CHIP.equals(session.text(CONSOLIDATED + "chipCloneDetectionSource"))) {
            fail(failures, CLONE_DETECTION_FAILED, "Chip clone detection did not succeed");
        }
        for (final String step : List.of("AA", "EACCA")) {
            final String status = session.text(VERIFICATION + step);
            if (status != null && !KNOWN_STATUSES.contains(status)) {
                fail(failures, CLONE_DETECTION_FAILED, "Unknown " + step + " status");
            }
        }
        for (final String step : List.of("HT", "DS", "CS", "AA", "EACCA")) {
            if (PRESENT_FAILED.equals(session.text(VERIFICATION + step))) {
                fail(failures, CLONE_DETECTION_FAILED, step + " failed");
            }
        }
        if (relyOnActiveAuthentication(session)) {
            if (!isBase64Between(session.text(VERIFICATION + "AAResult/challenge"), 8, 64)
                    || !StringUtils.hasText(session.text(VERIFICATION + "AAResult/response"))) {
                fail(failures, INVALID_SESSION_DATA, "Active authentication result is invalid");
            }
        } else if (relyOnChipAuthentication(session, settings)) {
            if (!StringUtils.hasText(session.text(VERIFICATION + "CAResult/keyId"))
                    || !StringUtils.hasText(session.text(VERIFICATION + "CAResult/encryptedResponseBytes"))) {
                fail(failures, INVALID_SESSION_DATA, "Chip authentication result is invalid");
            }
        } else {
            fail(failures, CLONE_DETECTION_FAILED, "Neither active authentication nor accepted chip authentication succeeded");
        }
    }

    private static void checkDocumentType(final ReadIdSessionView session, final DocumentType requestedType,
                                          final ReadIdEvaluationSettings settings, final List<FailedCheck> failures) {
        final DocumentType type = documentType(session.text("/documentContent/documentCode"), settings);
        if (type == null) {
            fail(failures, UNSUPPORTED_DOCUMENT, "Unsupported document code");
        } else if (type != requestedType) {
            fail(failures, DOCUMENT_TYPE_MISMATCH, "Document type does not match the requested type");
        }
    }

    /**
     * Maps the MRZ document code to the document type.
     */
    private static @Nullable DocumentType documentType(final @Nullable String code, final ReadIdEvaluationSettings settings) {
        if (code == null || !MRZ_DOCUMENT_CODE.matcher(code).matches()) {
            return null;
        }
        final String prefix = code.substring(0, 1).toUpperCase(Locale.ROOT);
        return switch (prefix) {
            case "P" -> DocumentType.PASSPORT;
            case "I" -> DocumentType.ID_CARD;
            case "A", "C" -> settings.additionalIdCardCodes().contains(prefix) ? DocumentType.ID_CARD : null;
            default -> null;
        };
    }

    private void checkExpiry(final ReadIdSessionView session, final List<FailedCheck> failures) {
        final LocalDate expiry = session.date("/documentContent/interpretedDateOfExpiry", "dd.MM.uuuu");
        if (expiry == null) {
            fail(failures, DOCUMENT_EXPIRY_INVALID, "Document expiry date is missing or invalid");
        } else if (expiry.isBefore(LocalDate.now(clock))) {
            fail(failures, DOCUMENT_EXPIRED, "Document is expired");
        }
    }

    private static void checkIssuingCountry(final ReadIdSessionView session, final ReadIdEvaluationSettings settings,
                                            final List<FailedCheck> failures) {
        final String country = ReadIdCountryCodes.normalize(session.text("/documentContent/issuingCountry"));
        if (country == null || settings.deniedIssuingCountries().contains(country)) {
            fail(failures, ISSUING_COUNTRY_DENIED, "Issuing country is missing or denied");
        }
    }

    private static boolean isBase64Between(final String value, final int minBytes, final int maxBytes) {
        if (value == null) {
            return false;
        }
        try {
            final int length = Base64.getDecoder().decode(value).length;
            return length >= minBytes && length <= maxBytes;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void fail(final List<FailedCheck> failures, final String code, final String message) {
        if (failures.stream().noneMatch(f -> f.code().equals(code))) {
            failures.add(FailedCheck.builder().code(code).message(message).build());
        }
    }
}
