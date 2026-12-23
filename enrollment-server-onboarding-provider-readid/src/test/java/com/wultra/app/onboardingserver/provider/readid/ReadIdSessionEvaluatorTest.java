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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.ZoneId;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.ReadIdTestSessions.ok;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdTestSessions.remove;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdTestSessions.set;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test for {@link ReadIdSessionEvaluator}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdSessionEvaluatorTest {

    private static final String SESSION_ID = "e5eb13ff-babd-428d-a9fb-ac537f5165c3";
    private static final String PROCESS_ID = "6946";
    private static final String VS = "/nfcSession/verificationStatus/";

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
    private static final ReadIdEvaluationSettings SETTINGS = settings(false, Set.of());

    private final ReadIdSessionEvaluator evaluator = new ReadIdSessionEvaluator(CLOCK);

    @Test
    void acceptsValidSession() {
        final ReadIdEvaluation result = evaluate(ok(), DocumentType.ID_CARD, SETTINGS);

        assertTrue(result.accepted(), () -> result.failedChecks().toString());
        assertFalse(result.retryable());
        assertFalse(result.foreign());
        assertTrue(result.failedChecks().isEmpty());
    }

    @ParameterizedTest
    @MethodSource("failures")
    void rejectsInvalidSession(final String expectedCode, final Consumer<ObjectNode> mutation) {
        final ObjectNode session = ok();
        mutation.accept(session);

        final ReadIdEvaluation result = evaluate(session, DocumentType.ID_CARD, SETTINGS);

        assertFalse(result.accepted());
        assertEquals(List.of(expectedCode), result.failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList());
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                args("SESSION_ID_MISMATCH", s -> set(s, "/sessionId", "other")),
                args("OPAQUE_ID_MISMATCH", s -> set(s, "/opaqueId", "other")),
                args("SESSION_TOO_OLD", s -> set(s, "/creationDate", "2026-11-01T00:00:00Z")),
                args("INVALID_SESSION_DATE", s -> set(s, "/creationDate", "2026-12-04T12:10:00Z")),
                args("INVALID_SESSION_DATE", s -> remove(s, "/creationDate")),
                args("UNSUPPORTED_SESSION", s -> set(s, "/sessionType", "LIGHT")),
                args("UNSUPPORTED_SESSION", s -> set(s, "/nfcSession/documentType", "OTHER")),
                args("UNSUPPORTED_SESSION", s -> set(s, "/documentContent/@odata.type", "#other")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, "/consolidatedIdentityData/chipVerification", "FAILED")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, "/consolidatedIdentityData/chipVerificationSource", "VISUAL_MANUAL")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, VS + "HT", "PRESENT_NOT_CHECKED")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, VS + "DS", "UNKNOWN")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> remove(s, VS + "CS")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, VS + "hashResults/0/storedHash", "AAAA")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, VS + "hashResults/2/computedHash", null)),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> set(s, VS + "hashResults/2/storedHash", "not base64!")),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> removeHashResult(s, 15)),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> removeHashResult(s, 11)),
                args("PASSIVE_AUTHENTICATION_FAILED", s -> removeHashResult(s, 2)),
                args("CLONE_DETECTION_FAILED", s -> set(s, "/consolidatedIdentityData/chipCloneDetection", "NOT_AVAILABLE")),
                args("CLONE_DETECTION_FAILED", s -> set(s, "/consolidatedIdentityData/chipCloneDetectionSource", "DTC")),
                args("CLONE_DETECTION_FAILED", s -> set(s, VS + "EACCA", "PRESENT_FAILED")),
                args("CLONE_DETECTION_FAILED", s -> set(s, VS + "AA", "PRESENT_NOT_CHECKED")),
                args("CLONE_DETECTION_FAILED", s -> set(s, VS + "AA", "SOMETHING_NEW")),
                args("INVALID_SESSION_DATA", s -> set(s, VS + "AAResult/challenge", "not base64!")),
                args("INVALID_SESSION_DATA", s -> set(s, VS + "AAResult/challenge", "AAAA")),
                args("INVALID_SESSION_DATA", s -> remove(s, VS + "AAResult/response")),
                args("DOCUMENT_TYPE_MISMATCH", s -> set(s, "/documentContent/documentCode", "P<")),
                args("UNSUPPORTED_DOCUMENT", s -> set(s, "/documentContent/documentCode", "V<")),
                args("UNSUPPORTED_DOCUMENT", s -> set(s, "/documentContent/documentCode", "AC")),
                args("UNSUPPORTED_DOCUMENT", s -> set(s, "/documentContent/documentCode", "INVALID")),
                args("UNSUPPORTED_DOCUMENT", s -> set(s, "/documentContent/documentCode", "P123")),
                args("UNSUPPORTED_DOCUMENT", s -> remove(s, "/documentContent/documentCode")),
                args("DOCUMENT_EXPIRED", s -> set(s, "/documentContent/interpretedDateOfExpiry", "03.12.2026")),
                args("DOCUMENT_EXPIRY_INVALID", s -> set(s, "/documentContent/interpretedDateOfExpiry", "00.07.2030")),
                args("DOCUMENT_EXPIRY_INVALID", s -> set(s, "/documentContent/interpretedDateOfExpiry", "garbage")),
                args("DOCUMENT_EXPIRY_INVALID", s -> remove(s, "/documentContent/interpretedDateOfExpiry")),
                args("ISSUING_COUNTRY_DENIED", s -> set(s, "/documentContent/issuingCountry", "UTO")),
                args("ISSUING_COUNTRY_DENIED", s -> remove(s, "/documentContent/issuingCountry")),
                args("FACE_IMAGE_MISSING", s -> set(s, "/documentContent/faceImages", List.of())),
                args("FACE_IMAGE_MISSING", s -> set(s, "/documentContent/faceImages", Collections.singletonList(null))),
                args("FACE_IMAGE_MISSING", s -> set(s, "/documentContent/faceImages", List.of(Map.of()))),
                args("FACE_IMAGE_MISSING", s -> ((ArrayNode) s.at("/documentContent/faceImages")).insertObject(0)),
                args("CLONE_DETECTION_FAILED", s -> set(s, VS + "EACCA", "SOMETHING_NEW"))
        );
    }

    @Test
    void documentExpiringTodayIsAccepted() {
        final ObjectNode session = ok();
        set(session, "/documentContent/interpretedDateOfExpiry", "04.12.2026");

        assertTrue(evaluate(session, DocumentType.ID_CARD, SETTINGS).accepted());
    }

    @Test
    void collectsAllFailures() {
        final ObjectNode session = ok();
        set(session, "/opaqueId", "other");
        set(session, VS + "DS", "PRESENT_FAILED");
        set(session, "/documentContent/faceImages", List.of());

        final ReadIdEvaluation result = evaluate(session, DocumentType.ID_CARD, SETTINGS);

        assertEquals(Set.of("OPAQUE_ID_MISMATCH", "PASSIVE_AUTHENTICATION_FAILED", "CLONE_DETECTION_FAILED", "FACE_IMAGE_MISSING"),
                Set.copyOf(result.failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList()));
        assertTrue(result.foreign());
    }

    @Test
    void unfinishedForeignSessionIsNotRetryable() {
        final ObjectNode session = ok();
        set(session, "/finish", "BUSY");
        set(session, "/opaqueId", "other");

        final ReadIdEvaluation result = evaluate(session, DocumentType.ID_CARD, SETTINGS);

        assertFalse(result.retryable());
        assertTrue(result.foreign());
        assertEquals(Set.of("OPAQUE_ID_MISMATCH"), Set.copyOf(result.failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList()));
    }

    @Test
    void documentExpiryUsesClockZone() {
        final ObjectNode session = ok();
        set(session, "/documentContent/interpretedDateOfExpiry", "04.12.2026");
        final Clock nextDayInPrague = Clock.fixed(Instant.parse("2026-12-04T23:30:00Z"), ZoneId.of("Europe/Prague"));

        final ReadIdEvaluation result = new ReadIdSessionEvaluator(nextDayInPrague)
                .evaluate(request(new ReadIdSessionView(session), PROCESS_ID, DocumentType.ID_CARD, SETTINGS));

        assertEquals(Set.of("DOCUMENT_EXPIRED"), Set.copyOf(result.failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList()));
    }

    @Test
    void settingsNormalizeCountriesAndIgnoreNulls() {
        final Set<String> denied = new HashSet<>(Set.of("D", "gbd"));
        denied.add(null);

        assertEquals(Set.of("DEU", "GBR"), new ReadIdEvaluationSettings(null, denied, false, null).deniedIssuingCountries());
    }

    @Test
    void unfinishedSessionIsRetryableOnly() {
        final ObjectNode session = ok();
        set(session, "/finish", "BUSY");

        final ReadIdEvaluation result = evaluate(session, DocumentType.ID_CARD, SETTINGS);

        assertFalse(result.accepted());
        assertTrue(result.retryable());
        assertFalse(result.foreign());
        assertEquals(1, result.failedChecks().size());
        assertEquals("SESSION_NOT_FINISHED", result.failedChecks().get(0).code());
    }

    @Test
    void missingFinishIsRetryable() {
        final ObjectNode session = ok();
        remove(session, "/finish");

        assertTrue(evaluate(session, DocumentType.ID_CARD, SETTINGS).retryable());
    }

    @Test
    void foreignFlagForMismatchedIdentity() {
        final ObjectNode other = ok();
        set(other, "/sessionId", "other");

        assertTrue(evaluate(other, DocumentType.ID_CARD, SETTINGS).foreign());
        assertTrue(new ReadIdSessionEvaluator(CLOCK).evaluate(request(new ReadIdSessionView(ok()), "other", DocumentType.ID_CARD, SETTINGS)).foreign());
    }

    @Test
    void passportIsAcceptedForPassportRequest() {
        final ReadIdSessionView view = new ReadIdSessionView(ReadIdTestSessions.load("session-passport.json"));

        assertTrue(evaluator.evaluate(request(view, PROCESS_ID, DocumentType.PASSPORT, SETTINGS)).accepted());
        assertFalse(evaluator.evaluate(request(view, PROCESS_ID, DocumentType.ID_CARD, SETTINGS)).accepted());
    }

    @Test
    void additionalIdCardCodesAreAccepted() {
        final ObjectNode session = ok();
        set(session, "/documentContent/documentCode", "AC");

        assertTrue(evaluate(session, DocumentType.ID_CARD, settings(false, Set.of("A"))).accepted());
    }

    @Test
    void hashOfUnreadDatagroupIsIgnored() {
        final ObjectNode session = ok();
        ((ArrayNode) session.at(VS + "hashResults")).addObject()
                .put("dataGroup", 3).put("computedHash", "AAAA").put("storedHash", "BBBB");

        assertTrue(evaluate(session, DocumentType.ID_CARD, SETTINGS).accepted());
    }

    @Test
    void mismatchingHashOfReadDatagroupIsRejected() {
        final ObjectNode session = ok();
        ((ArrayNode) session.at("/nfcSession/data")).addObject().put("datagroup", "EF_DG7");
        ((ArrayNode) session.at(VS + "hashResults")).addObject()
                .put("dataGroup", 7).put("computedHash", "AAAA").put("storedHash", "BBBB");

        assertEquals(List.of("PASSIVE_AUTHENTICATION_FAILED"),
                evaluate(session, DocumentType.ID_CARD, SETTINGS).failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList());
    }

    @Test
    void chipAuthenticationOnlyRequiresSetting() {
        final ObjectNode session = ok();
        set(session, VS + "AA", "NOT_PRESENT");
        set(session, VS + "CAResult/keyId", "1");
        set(session, VS + "CAResult/encryptedResponseBytes", "AAAA");

        assertEquals(List.of("CLONE_DETECTION_FAILED"),
                evaluate(session, DocumentType.ID_CARD, SETTINGS).failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList());
        assertTrue(evaluate(session, DocumentType.ID_CARD, settings(true, Set.of())).accepted());

        remove(session, VS + "CAResult/keyId");
        assertEquals(List.of("INVALID_SESSION_DATA"),
                evaluate(session, DocumentType.ID_CARD, settings(true, Set.of())).failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList());
    }

    @Test
    void unknownVerdictOfUnusedCloneDetectionIsAccepted() {
        final ObjectNode session = ok();
        set(session, VS + "EACCA", "UNKNOWN");
        assertTrue(evaluate(session, DocumentType.ID_CARD, SETTINGS).accepted());

        set(session, VS + "AA", "UNKNOWN");
        assertEquals(List.of("CLONE_DETECTION_FAILED"),
                evaluate(session, DocumentType.ID_CARD, settings(true, Set.of())).failedChecks().stream().map(ReadIdEvaluation.FailedCheck::code).toList());
    }

    @Test
    void rejectReasonJoinsFixedMessages() {
        final ObjectNode session = ok();
        set(session, "/documentContent/interpretedDateOfExpiry", "01.01.2020");
        set(session, "/documentContent/faceImages", List.of());

        assertEquals("Document is expired; Face image is missing",
                evaluate(session, DocumentType.ID_CARD, SETTINGS).rejectReason());
        assertNull(evaluate(ok(), DocumentType.ID_CARD, SETTINGS).rejectReason());
    }

    @Test
    void failureMessagesDoNotContainSessionValues() {
        final ObjectNode session = ok();
        set(session, "/sessionType", "SECRET_TYPE");
        set(session, "/documentContent/documentCode", "SECRET_CODE");
        set(session, "/documentContent/issuingCountry", "SECRET_COUNTRY");
        set(session, "/documentContent/interpretedDateOfExpiry", "01.01.2020");
        set(session, "/creationDate", "2026-01-01T00:00:00Z");
        set(session, VS + "HT", "SECRET_STATUS");
        set(session, VS + "HTReason", "SECRET_REASON");
        set(session, VS + "DS", "PRESENT_FAILED");
        set(session, VS + "DSReason", "SECRET_REASON");

        final String messages = evaluate(session, DocumentType.PASSPORT, SETTINGS).failedChecks().toString();

        assertFalse(messages.isEmpty());
        for (final String value : new String[] {"SECRET", "2020", "2026", "PRESENT_FAILED"}) {
            assertFalse(messages.contains(value), value);
        }
        final ObjectNode unfinished = ok();
        set(unfinished, "/finish", "SECRET_FINISH");
        assertFalse(evaluate(unfinished, DocumentType.ID_CARD, SETTINGS).failedChecks().toString().contains("SECRET"));
    }

    @Test
    void viewToStringContainsOnlySessionId() {
        assertEquals("ReadIdSessionView{sessionId=" + SESSION_ID + "}", new ReadIdSessionView(ok()).toString());
    }

    private ReadIdEvaluation evaluate(final ObjectNode session, final DocumentType type, final ReadIdEvaluationSettings settings) {
        return evaluator.evaluate(request(new ReadIdSessionView(session), PROCESS_ID, type, settings));
    }

    private static ReadIdEvaluationRequest request(final ReadIdSessionView view, final String processId, final DocumentType type, final ReadIdEvaluationSettings settings) {
        return ReadIdEvaluationRequest.builder().session(view).requestedSessionId(SESSION_ID).processId(processId).requestedType(type).settings(settings).build();
    }

    private static ReadIdEvaluationSettings settings(final boolean chipAuthenticationOnly, final Set<String> idCardCodes) {
        return new ReadIdEvaluationSettings(Duration.ofDays(7), Set.of("UTO"), chipAuthenticationOnly, idCardCodes);
    }

    private static Arguments args(final String code, final Consumer<ObjectNode> mutation) {
        return Arguments.of(code, mutation);
    }

    private static void removeHashResult(final ObjectNode session, final int datagroup) {
        final var hashResults = (ArrayNode) session.at(VS + "hashResults");
        for (int i = 0; i < hashResults.size(); i++) {
            if (hashResults.get(i).path("dataGroup").intValue() == datagroup) {
                hashResults.remove(i);
                return;
            }
        }
    }
}
