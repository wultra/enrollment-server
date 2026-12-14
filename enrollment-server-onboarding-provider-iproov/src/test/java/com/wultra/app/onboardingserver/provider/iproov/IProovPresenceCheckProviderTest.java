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
package com.wultra.app.onboardingserver.provider.iproov;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wultra.app.enrollmentserver.model.enumeration.PresenceCheckStatus;
import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetail;
import com.wultra.app.enrollmentserver.model.integration.PresenceCheckResult;
import com.wultra.app.enrollmentserver.model.integration.SessionInfo;
import com.wultra.app.onboardingserver.api.errorhandling.PresenceCheckException;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.core.rest.client.base.RestClientException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Test for {@link IProovPresenceCheckProvider} using a mocked iProov REST API.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@ExtendWith(MockitoExtension.class)
class IProovPresenceCheckProviderTest {

    private static final String DUMMY_SENSITIVE_DATA = "top secret";

    private static final String ENROL_TOKEN_RESPONSE = """
            {"token":"enrolToken","user_id":"user"}""";

    @Mock
    private IProovRestApiService restApiService;

    private IProovPresenceCheckProvider tested;

    private final OwnerId ownerId = new OwnerId();

    private final SessionInfo sessionInfo = new SessionInfo();

    private final Image photo = Image.builder()
            .filename("FaceImage.jpg")
            .data(new byte[]{1})
            .build();

    private final Logger providerLogger = (Logger) LoggerFactory.getLogger(IProovPresenceCheckProvider.class);

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void setUp() {
        ownerId.setActivationId("activation-1");
        ownerId.setUserId("user-1");
        sessionInfo.getSessionAttributes().put("iProovVerificationToken", "token");
        tested = new IProovPresenceCheckProvider(new IProovConfig().objectMapperIproov(), restApiService);
        appender.start();
        providerLogger.addAppender(appender);
        providerLogger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void tearDown() {
        providerLogger.detachAppender(appender);
        providerLogger.setLevel(null);
    }

    @Test
    void testGetResult_passed_noDetails() throws Exception {
        stubBody("""
                {"passed": true, "reason": "ok", "frame_available": "false"}
                """);

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.ACCEPTED, result.getStatus());
        assertNull(result.getRejectReason());
        assertNull(result.getDetails());
    }

    @Test
    void testGetResult_rejected_detailsMapped() throws Exception {
        stubBody(fixture("iproov/validate-rejected.json"));

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.REJECTED, result.getStatus());
        assertEquals("Rejected by provider", result.getRejectReason());
        assertNull(result.getErrorDetail());
        assertEquals(
                List.of(
                        PresenceCheckDetail.failCategory("user_related_issue"),
                        PresenceCheckDetail.feedbackCode("user_obscured_face"),
                        PresenceCheckDetail.failedSignal("multiple_faces-single_face")),
                result.getDetails());
    }

    @Test
    void testGetResult_rejectedWithoutSignals_emptyDetails() throws Exception {
        stubBody("""
                {"passed": false, "reason": "Sorry, ambiguous outcome"}
                """);

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.REJECTED, result.getStatus());
        assertEquals(List.of(), result.getDetails());
    }

    @Test
    void testGetResult_passedWithUnknownUserFeedbackCode_accepted() throws Exception {
        stubBody("""
                {"passed": true, "user_feedback_codes": ["ufc_unknown_code", "ufc_eyewear"]}
                """);

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.ACCEPTED, result.getStatus());
    }

    @Test
    void testGetResult_rejectedWithNullAndUnknownCodes_skipped() throws Exception {
        stubBody("""
                {"passed": false, "fail_categories": [null], "feedback_codes": ["unknown_code", "user_glasses", null]}
                """);

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.REJECTED, result.getStatus());
        assertEquals(List.of(PresenceCheckDetail.feedbackCode("user_glasses")), result.getDetails());
    }

    @Test
    void testGetResult_rejectedWithAllSignalsFailed_allListed() throws Exception {
        stubBody("""
                {"passed": false, "signals": {
                    "anti_spoofing": {"passed": false},
                    "matching": {"passed": false},
                    "multiple_faces": {"single_face": {"found": false}, "face_consistent": {"passed": false}},
                    "return_frame_quality": {"blur": "Poor"}}}
                """);

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(
                List.of(
                        PresenceCheckDetail.failedSignal("anti_spoofing"),
                        PresenceCheckDetail.failedSignal("matching"),
                        PresenceCheckDetail.failedSignal("multiple_faces-single_face"),
                        PresenceCheckDetail.failedSignal("multiple_faces-face_consistent")),
                result.getDetails());
    }

    @Test
    void testGetResult_missingPassed_exception() throws Exception {
        stubBody("""
                {"reason": "Sorry, ambiguous outcome"}
                """);

        assertThrows(PresenceCheckException.class, () -> tested.getResult(ownerId, sessionInfo));
    }

    @Test
    void testGetResult_unparsableBody_noLeak() throws Exception {
        stubBody("not-a-json " + DUMMY_SENSITIVE_DATA);

        final PresenceCheckException e = assertThrows(PresenceCheckException.class, () -> tested.getResult(ownerId, sessionInfo));

        assertFalse(e.getMessage().contains(DUMMY_SENSITIVE_DATA));
        assertNull(e.getCause());
        assertNoLeakInLogs();
    }

    @Test
    void testGetResult_httpError_failedWithoutLeak() throws Exception {
        when(restApiService.validateVerification(ownerId, "token"))
                .thenThrow(new RestClientException("Error " + DUMMY_SENSITIVE_DATA, HttpStatus.SERVICE_UNAVAILABLE,
                        "{\"feedback_codes\": [\"" + DUMMY_SENSITIVE_DATA + "\"]}", null));

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.FAILED, result.getStatus());
        assertNull(result.getDetails());
        assertFalse(result.getErrorDetail().contains(DUMMY_SENSITIVE_DATA));
        assertTrue(result.getErrorDetail().contains("503"));
        assertNoLeakInLogs();
    }

    @Test
    void testGetResult_badRequestError_failedWithoutLeak() throws Exception {
        when(restApiService.validateVerification(ownerId, "token"))
                .thenThrow(new RestClientException("Error " + DUMMY_SENSITIVE_DATA, HttpStatus.BAD_REQUEST,
                        "{\"error\": \"invalid_token\", \"error_description\": \"" + DUMMY_SENSITIVE_DATA + "\"}", null));

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.FAILED, result.getStatus());
        assertNull(result.getDetails());
        assertFalse(result.getErrorDetail().contains(DUMMY_SENSITIVE_DATA));
        assertNoLeakInLogs();
    }

    @Test
    void testGetResult_badRequestWithoutError_failedWithStatusOnly() throws Exception {
        when(restApiService.validateVerification(ownerId, "token"))
                .thenThrow(new RestClientException("Error", HttpStatus.BAD_REQUEST, "{\"error_description\": \"" + DUMMY_SENSITIVE_DATA + "\"}", null));

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.FAILED, result.getStatus());
        assertTrue(result.getErrorDetail().contains("400"));
        assertFalse(result.getErrorDetail().contains("error="));
        assertFalse(result.getErrorDetail().contains(DUMMY_SENSITIVE_DATA));
    }

    @Test
    void testGetResult_badRequestWithNullError_failedWithStatusOnly() throws Exception {
        when(restApiService.validateVerification(ownerId, "token"))
                .thenThrow(new RestClientException("Error", HttpStatus.BAD_REQUEST, "{\"error\": null}", null));

        final PresenceCheckResult result = tested.getResult(ownerId, sessionInfo);

        assertEquals(PresenceCheckStatus.FAILED, result.getStatus());
        assertFalse(result.getErrorDetail().contains("error="));
    }

    @Test
    void testGetResult_httpErrorUnparsableBadRequest_noLeak() throws Exception {
        when(restApiService.validateVerification(ownerId, "token"))
                .thenThrow(new RestClientException("Error", HttpStatus.BAD_REQUEST, "garbage " + DUMMY_SENSITIVE_DATA, null));

        final PresenceCheckException e = assertThrows(PresenceCheckException.class, () -> tested.getResult(ownerId, sessionInfo));

        assertFalse(e.getMessage().contains(DUMMY_SENSITIVE_DATA));
        assertNoLeakInLogs();
    }

    @Test
    void testInitPresenceCheck_imageRejected_presenceCheckException() throws Exception {
        stubEnrolFailure(HttpStatus.BAD_REQUEST, """
                {"error":"no_face_found"}""");

        final PresenceCheckException result = assertThrows(PresenceCheckException.class, () -> tested.initPresenceCheck(ownerId, photo));

        assertTrue(result.getMessage().contains("no_face_found"), result.getMessage());
        assertTrue(result.getMessage().contains("400"), result.getMessage());
    }

    @Test
    void testInitPresenceCheck_enrolServerError_remoteCommunicationException() throws Exception {
        stubEnrolFailure(HttpStatus.BAD_GATEWAY, "bad gateway");

        final RemoteCommunicationException result = assertThrows(RemoteCommunicationException.class, () -> tested.initPresenceCheck(ownerId, photo));

        assertTrue(result.getMessage().contains("bad gateway"), result.getMessage());
        assertTrue(result.getMessage().contains("502"), result.getMessage());
    }

    @Test
    void testInitPresenceCheck_enrolRateLimited_remoteCommunicationException() throws Exception {
        stubEnrolFailure(HttpStatus.TOO_MANY_REQUESTS, "too many requests");

        final RemoteCommunicationException result = assertThrows(RemoteCommunicationException.class, () -> tested.initPresenceCheck(ownerId, photo));

        assertTrue(result.getMessage().contains("429"), result.getMessage());
    }

    private void stubEnrolFailure(final HttpStatus status, final String responseBody) throws Exception {
        when(restApiService.generateEnrolToken(ownerId)).thenReturn(ResponseEntity.ok(ENROL_TOKEN_RESPONSE));
        when(restApiService.enrolUserImageForToken("enrolToken", photo, ownerId))
                .thenThrow(new RestClientException("Error", status, responseBody, null));
    }

    private void stubBody(final String body) throws Exception {
        when(restApiService.validateVerification(ownerId, "token")).thenReturn(ResponseEntity.ok(body));
    }

    private void assertNoLeakInLogs() {
        appender.list.forEach(event -> assertFalse(event.getFormattedMessage().contains(DUMMY_SENSITIVE_DATA), event.getFormattedMessage()));
    }

    private static String fixture(final String path) throws IOException {
        try (var stream = IProovPresenceCheckProviderTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
