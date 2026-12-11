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
package com.wultra.app.onboardingserver.impl.service;

import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentStatusRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentVerificationSdkInitRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentVerifyRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.IdentityVerificationInitRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.IdentityVerificationStatusRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.PresenceCheckInitRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.response.IdentityVerificationStatusResponse;
import com.wultra.app.enrollmentserver.api.model.onboarding.response.data.DocumentMetadataResponseDto;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationPhase;
import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.onboardingserver.EnrollmentServerTestApplication;
import com.wultra.app.onboardingserver.api.provider.PresenceCheckProvider;
import com.wultra.core.rest.client.base.DefaultRestClient;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientConfiguration;
import com.wultra.core.rest.client.base.RestClientException;
import com.wultra.security.powerauth.client.model.request.ListActivationFlagsRequest;
import com.wultra.security.powerauth.client.model.request.UpdateActivationFlagsRequest;
import com.wultra.security.powerauth.client.model.response.ListActivationFlagsResponse;
import com.wultra.security.powerauth.client.v4.PowerAuthClient;
import com.wultra.security.powerauth.rest.api.spring.authentication.impl.PowerAuthActivationImpl;
import com.wultra.security.powerauth.rest.api.spring.authentication.impl.PowerAuthApiAuthenticationImpl;
import com.wultra.security.powerauth.rest.api.spring.encryption.EncryptionContext;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.wultra.app.enrollmentserver.model.enumeration.DocumentStatus.ACCEPTED;
import static com.wultra.app.enrollmentserver.model.enumeration.DocumentStatus.FAILED;
import static com.wultra.app.enrollmentserver.model.enumeration.DocumentStatus.REJECTED;
import static com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationPhase.DOCUMENT_UPLOAD;
import static com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationPhase.PRESENCE_CHECK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * End-to-end test of the ReadID NFC walkthrough as driven by the mobile app: the app calls the onboarding REST service,
 * the real {@code ReadIdDocumentVerificationProvider} talks to a mock ReadID backend serving an anonymised session of
 * the ReadID Utopia specimen ID card, modified to simulate scan problems, retries, document and data problems,
 * tampered chips and backend failures.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@SpringBootTest(classes = EnrollmentServerTestApplication.class)
@ActiveProfiles("test")
@Sql(executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:readid-e2e;DB_CLOSE_ON_EXIT=FALSE",
        "spring.task.scheduling.enabled=false",
        "enrollment-server-onboarding.document-verification.provider=readid",
        ReadIdNfcEndToEndIntTest.READID + "restClientConfig.baseUrl=https://readid.example",
        ReadIdNfcEndToEndIntTest.READID + "serverAccessKey=" + ReadIdNfcEndToEndIntTest.SERVER_ACCESS_KEY,
        ReadIdNfcEndToEndIntTest.READID + "sdkAccessKey=" + ReadIdNfcEndToEndIntTest.SDK_ACCESS_KEY,
        ReadIdNfcEndToEndIntTest.READID + "deniedIssuingCountries=DEU"
})
class ReadIdNfcEndToEndIntTest {

    static final String READID = "enrollment-server-onboarding.document-verification.readid.";
    static final String SERVER_ACCESS_KEY = "server-key-e2e-4d1a";
    static final String SDK_ACCESS_KEY = "sdk-key-e2e-8c2f";

    private static final ReadIdBackend READID_BACKEND = new ReadIdBackend();
    private static final String SESSION_ID = "3b9e6f21-7c4d-4a8e-b1f5-9d2c0e7a4b68";
    private static final String PASSPORT_SESSION_ID = "0f6d3c2a-5b7e-4c1d-9a8f-2e4b6d8c0a13";
    private static final byte[] FACE_IMAGE = resource("readid/dg2-face-sample.jpg");
    private static final AtomicInteger PROCESS_COUNTER = new AtomicInteger();
    private static final long ONE_DOCUMENT = 301;
    private static final long TWO_DOCUMENTS = 302;

    @TestBean(name = "readIdRestClient")
    private RestClient readIdRestClient;

    @TestBean(name = "readIdClock")
    private Clock readIdClock;

    @MockitoBean
    private PowerAuthClient powerAuthClient;

    @MockitoSpyBean
    private PresenceCheckProvider presenceCheckProvider;

    @Autowired
    private IdentityVerificationRestService restService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    static RestClient readIdRestClient() {
        final RestClientConfiguration config = new RestClientConfiguration();
        config.setBaseUrl(READID_BACKEND.baseUrl());
        final HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        config.setDefaultHttpHeaders(headers);
        try {
            return new DefaultRestClient(config);
        } catch (RestClientException e) {
            throw new IllegalStateException(e);
        }
    }

    static Clock readIdClock() {
        return Clock.fixed(Instant.parse("2026-12-04T11:40:00Z"), ZoneOffset.UTC);
    }

    @BeforeEach
    void setUp() throws Exception {
        READID_BACKEND.reset();
        // PowerAuth activation flags: VERIFICATION_PENDING until the identity verification is initialized
        final Map<String, List<String>> flags = new ConcurrentHashMap<>();
        when(powerAuthClient.listActivationFlags(any(ListActivationFlagsRequest.class), any(MultiValueMap.class), any(MultiValueMap.class)))
                .thenAnswer(invocation -> {
                    final ListActivationFlagsResponse response = new ListActivationFlagsResponse();
                    final String activationId = invocation.<ListActivationFlagsRequest>getArgument(0).getActivationId();
                    response.getActivationFlags().addAll(flags.getOrDefault(activationId, List.of("VERIFICATION_PENDING")));
                    return response;
                });
        when(powerAuthClient.updateActivationFlags(any(UpdateActivationFlagsRequest.class), any(MultiValueMap.class), any(MultiValueMap.class)))
                .thenAnswer(invocation -> {
                    final UpdateActivationFlagsRequest request = invocation.getArgument(0);
                    flags.put(request.getActivationId(), List.copyOf(request.getActivationFlags()));
                    return null;
                });
    }

    @AfterAll
    static void stopBackend() throws IOException {
        READID_BACKEND.close();
    }

    @Test
    void testHappyPath_documentAccepted_faceImageUsedForPresenceCheck() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));

        app.initIdentityVerification();
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);

        final Map<String, String> sdk = app.initSdk();
        assertThat(sdk.get("readid-access-token")).startsWith("sdk-token-");
        assertThat(sdk)
                .containsEntry("readid-base-url", "https://readid.example/odata/v1/ODataServlet/")
                .containsEntry("readid-opaque-id", app.processId);

        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).singleElement().satisfies(document -> {
            assertThat(document.getStatus()).isEqualTo(ACCEPTED);
            assertThat(document.getType()).isEqualTo(DocumentType.ID_CARD);
            assertThat(document.getErrors()).isNull();
        });
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
        assertThat(READID_BACKEND.calls()).extracting(call -> call.replaceFirst("-\\d+$", "")).containsExactly(
                "POST /api/v1/sessions/" + SESSION_ID + "/finish sdk-token",
                "GET Sessions('" + SESSION_ID + "') server-token",
                "GET /odata/v1/Streams/" + SESSION_ID + "/faceImage/0 server-token",
                "DELETE Sessions('" + SESSION_ID + "') server-token");
        assertThat(extractedData(app.processId)).contains(
                "\"givenNames\":\"Timo-René HÆrmanus\"", "\"surname\":\"Dérriksen Jänsen\"",
                "\"documentNumber\":\"AX66K69P2\"", "\"dateOfBirth\":\"1995-08-16\"");
        assertThat(faceImageCount(app.processId)).isOne();

        app.initPresenceCheck();

        final ArgumentCaptor<Image> photo = ArgumentCaptor.forClass(Image.class);
        verify(presenceCheckProvider).initPresenceCheck(any(), photo.capture());
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(photo.getValue().getData()));
        assertThat(image).as("DG2 face image decodable as JPEG").isNotNull();
        assertThat(image.getWidth()).isGreaterThanOrEqualTo(400);
    }

    static Stream<SessionCase> acceptedSessions() {
        return Stream.of(
                new SessionCase("document expiring today", DocumentType.ID_CARD,
                        session -> document(session).put("interpretedDateOfExpiry", "04.12.2026"),
                        "\"dateOfExpiry\":\"2026-12-04\""),
                new SessionCase("DG11 not read, truncated MRZ names", DocumentType.ID_CARD,
                        session -> withoutDatagroup(session, 11),
                        "\"givenNames\":\"TIMO RENE HA\"", "\"surname\":\"DERRIKSEN JANSEN\""));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedSessions")
    void testSessionVariant_accepted(final SessionCase sessionCase) throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(sessionCase.session(app.processId));

        app.initIdentityVerification();
        app.verify(sessionCase.type(), SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(ACCEPTED);
        assertThat(extractedData(app.processId)).contains(sessionCase.expected());
    }

    static Stream<SessionCase> rejectedSessions() {
        return Stream.of(
                new SessionCase("card removed before DG2 was read", DocumentType.ID_CARD, session -> {
                    withoutDatagroup(session, 2);
                    document(session).putArray("faceImages");
                }, "PASSIVE_AUTHENTICATION_FAILED", "FACE_IMAGE_MISSING"),
                new SessionCase("wrong access key, nothing read", DocumentType.ID_CARD, session -> {
                    session.remove(List.of("documentContent", "consolidatedIdentityData"));
                    accessControl(session).put("BAC", "PRESENT_FAILED").put("BACReason", "INSUFFICIENT_CREDENTIALS");
                    nfc(session).putArray("data");
                    verification(session).putArray("hashResults");
                }, "UNSUPPORTED_SESSION", "PASSIVE_AUTHENTICATION_FAILED", "CLONE_DETECTION_FAILED", "FACE_IMAGE_MISSING"),
                new SessionCase("session started too long ago", DocumentType.ID_CARD,
                        session -> session.put("creationDate", "2026-12-04T09:38:28.715Z"), "SESSION_TOO_OLD"),
                new SessionCase("session created in the future", DocumentType.ID_CARD,
                        session -> session.put("creationDate", "2026-12-04T12:40:00Z"), "INVALID_SESSION_DATE"),
                new SessionCase("expired document", DocumentType.ID_CARD,
                        session -> document(session).put("interpretedDateOfExpiry", "03.12.2026"), "DOCUMENT_EXPIRED"),
                new SessionCase("impossible expiry date", DocumentType.ID_CARD,
                        session -> document(session).put("interpretedDateOfExpiry", "31.02.2030"), "DOCUMENT_EXPIRY_INVALID"),
                new SessionCase("missing expiry date", DocumentType.ID_CARD,
                        session -> document(session).remove("interpretedDateOfExpiry"), "DOCUMENT_EXPIRY_INVALID"),
                new SessionCase("denied issuing country, German MRZ code D", DocumentType.ID_CARD,
                        session -> document(session).put("issuingCountry", "D<<"), "ISSUING_COUNTRY_DENIED"),
                new SessionCase("malformed issuing country", DocumentType.ID_CARD,
                        session -> document(session).put("issuingCountry", "12<"), "ISSUING_COUNTRY_DENIED"),
                new SessionCase("missing issuing country", DocumentType.ID_CARD,
                        session -> document(session).put("issuingCountry", ""), "ISSUING_COUNTRY_DENIED"),
                new SessionCase("driving licence", DocumentType.ID_CARD, session -> {
                    nfc(session).put("documentType", "EU_EDL");
                    document(session).put("@odata.type", "#nl.innovalor.mrtd.model.EDLDocumentContent");
                }, "UNSUPPORTED_SESSION"),
                new SessionCase("crew member certificate", DocumentType.ID_CARD,
                        session -> document(session).put("documentCode", "AC"), "UNSUPPORTED_DOCUMENT"),
                new SessionCase("ID card submitted as passport", DocumentType.PASSPORT, session -> { }, "DOCUMENT_TYPE_MISMATCH"),
                new SessionCase("tampered DG1, hash mismatch", DocumentType.ID_CARD, session -> {
                    ((ObjectNode) verification(session).get("hashResults").get(0)).put("computedHash", "bWFuaXB1bGF0ZWQtZGcxLWNvbnRlbnQtaGFzaC0xMjM=");
                    verification(session).put("HT", "PRESENT_FAILED").put("HTReason", "HASH_MISMATCH_FAILURE");
                    consolidated(session).put("chipVerification", "FAILED");
                }, "PASSIVE_AUTHENTICATION_FAILED"),
                new SessionCase("forged document signer signature", DocumentType.ID_CARD, session -> {
                    verification(session).put("DS", "PRESENT_FAILED").put("DSReason", "SIGNATURE_FAILURE");
                    consolidated(session).put("chipVerification", "FAILED");
                }, "PASSIVE_AUTHENTICATION_FAILED", "CLONE_DETECTION_FAILED"),
                new SessionCase("untrusted country signing CA", DocumentType.ID_CARD, session -> {
                    verification(session).put("CS", "PRESENT_FAILED").put("CSReason", "COULD_NOT_BUILD_CHAIN_FAILURE");
                    consolidated(session).put("chipVerification", "FAILED");
                }, "PASSIVE_AUTHENTICATION_FAILED"),
                new SessionCase("cloned chip, active authentication failed", DocumentType.ID_CARD, session -> {
                    verification(session).put("AA", "PRESENT_FAILED").put("AAReason", "SIGNATURE_FAILURE");
                    consolidated(session).put("chipCloneDetection", "FAILED");
                }, "CLONE_DETECTION_FAILED"),
                new SessionCase("chip authentication only, not accepted", DocumentType.ID_CARD, session -> {
                    withoutDatagroup(session, 15);
                    verification(session).put("AA", "NOT_PRESENT").put("AAReason", "NOT_SUPPORTED").remove("AAResult");
                }, "CLONE_DETECTION_FAILED"),
                new SessionCase("neither active nor chip authentication", DocumentType.ID_CARD, session -> {
                    withoutDatagroup(session, 14);
                    withoutDatagroup(session, 15);
                    verification(session).put("AA", "NOT_PRESENT").put("AAReason", "NOT_SUPPORTED")
                            .put("EACCA", "NOT_PRESENT").put("EACCAReason", "NOT_SUPPORTED").remove("AAResult");
                    consolidated(session).put("chipCloneDetection", "NOT_AVAILABLE");
                }, "CLONE_DETECTION_FAILED"),
                new SessionCase("active authentication result without challenge", DocumentType.ID_CARD,
                        session -> ((ObjectNode) verification(session).get("AAResult")).remove("challenge"), "INVALID_SESSION_DATA"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedSessions")
    void testProblematicSession_rejectedWithoutPhotoAndPersonalData(final SessionCase sessionCase) throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(sessionCase.session(app.processId));

        app.initIdentityVerification();
        app.verify(sessionCase.type(), SESSION_ID);

        assertRejected(app, sessionCase.expected());
        assertThat(READID_BACKEND.calls()).noneMatch(call -> call.contains("/faceImage/"))
                .last().asString().startsWith("DELETE Sessions('" + SESSION_ID + "')");
    }

    @Test
    void testFaceImageNotConvertible_rejectedWithoutPhoto() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));
        READID_BACKEND.respond("GET /faceImage/0", status(422));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertRejected(app, "FACE_IMAGE_UNSUPPORTED_FORMAT");
        assertThat(READID_BACKEND.calls()).last().asString().startsWith("DELETE Sessions('" + SESSION_ID + "')");
    }

    @Test
    void testRejectedSession_retryWithNewScanAccepted() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        final ObjectNode cloned = session(SESSION_ID, app.processId);
        verification(cloned).put("AA", "PRESENT_FAILED");
        READID_BACKEND.serveSession(cloned);

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).singleElement().satisfies(document -> {
            assertThat(document.getStatus()).isEqualTo(REJECTED);
            assertThat(document.getErrors()).containsExactly("Error verifying the document.");
        });
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);

        READID_BACKEND.reset();
        READID_BACKEND.serveSession(session(PASSPORT_SESSION_ID, app.processId));
        app.verify(DocumentType.ID_CARD, PASSPORT_SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactlyInAnyOrder(REJECTED, ACCEPTED);
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
    }

    @Test
    void testBusySession_rereadOnce_accepted() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        final ObjectNode session = session(SESSION_ID, app.processId);
        READID_BACKEND.serveSession(session.deepCopy().put("finish", "BUSY"), session);

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(ACCEPTED);
        assertThat(READID_BACKEND.calls()).filteredOn(call -> call.startsWith("GET Sessions(")).hasSize(2);
    }

    /**
     * The SDK is still uploading (BUSY) or the user cancelled the scan (NOT_STARTED): the session is kept for a retry.
     */
    @ParameterizedTest
    @ValueSource(strings = {"BUSY", "NOT_STARTED"})
    void testUnfinishedSession_failedAndKept_retryAccepted(final String finish) throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        final ObjectNode session = session(SESSION_ID, app.processId);
        READID_BACKEND.serveSession(session.deepCopy().put("finish", finish));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(FAILED);
        assertThat(errorDetail(app.processId)).isEqualTo("documentVerificationFailed");
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);
        assertThat(READID_BACKEND.calls()).noneMatch(call -> call.startsWith("DELETE"));

        READID_BACKEND.reset();
        READID_BACKEND.serveSession(session);
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).contains(ACCEPTED);
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 503})
    void testReadIdFailure_failedAndKept_retryAccepted(final int httpStatus) throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));
        READID_BACKEND.respond("GET Sessions(", status(httpStatus), ReadIdBackend.json(session(SESSION_ID, app.processId).toString()));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(FAILED);
        assertThat(READID_BACKEND.calls()).noneMatch(call -> call.startsWith("DELETE"));

        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).contains(ACCEPTED);
        final List<String> tokens = READID_BACKEND.calls().stream()
                .filter(call -> call.startsWith("GET Sessions("))
                .map(call -> call.substring(call.lastIndexOf(' ') + 1))
                .toList();
        assertThat(tokens).hasSize(2);
        if (httpStatus == 401) {
            assertThat(tokens.get(1)).as("rejected server token renewed").isNotEqualTo(tokens.get(0));
        }
    }

    @Test
    void testSessionDeletionFails_documentStillAccepted() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));
        READID_BACKEND.respond("DELETE Sessions(", status(500));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(ACCEPTED);
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
        assertThat(READID_BACKEND.calls()).last().asString().startsWith("DELETE Sessions(");
    }

    @Test
    void testUnknownOrDeletedSession_rejectedAsSessionNotFound() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.respond("POST /finish", status(404).setBody("{\"code\":404}"));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);
        app.verify(DocumentType.ID_CARD, "not-a-readid-session");

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(REJECTED, REJECTED);
        assertThat(documentResultColumns("verification_result", app.processId))
                .hasSize(2).allSatisfy(result -> assertThat(result).contains("SESSION_NOT_FOUND"));
        assertThat(READID_BACKEND.calls()).singleElement().asString().startsWith("POST /api/v1/sessions/" + SESSION_ID + "/finish");
    }

    @Test
    void testAcceptedSessionSubmittedAgain_rejectedAsSessionNotFound() throws Exception {
        final MobileApp app = new MobileApp(TWO_DOCUMENTS);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        READID_BACKEND.reset();
        READID_BACKEND.respond("POST /finish", status(404).setBody("{\"code\":404}"));
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactlyInAnyOrder(ACCEPTED, REJECTED);
        assertThat(faceImageCount(app.processId)).isOne();
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);
    }

    /**
     * A session of another process (opaque ID) or another session than requested is rejected, kept, and not stored.
     */
    @ParameterizedTest
    @ValueSource(strings = {"opaqueId", "sessionId"})
    void testForeignSession_rejectedAndNotDeleted(final String field) throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        READID_BACKEND.serveSession(session(SESSION_ID, app.processId).put(field, "opaqueId".equals(field) ? "other-process" : PASSPORT_SESSION_ID));

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertRejected(app, "opaqueId".equals(field) ? "OPAQUE_ID_MISMATCH" : "SESSION_ID_MISMATCH");
        assertThat(verificationResult(app.processId)).doesNotContain("hashResults", "issuingCountry");
        assertThat(READID_BACKEND.calls()).noneMatch(call -> call.startsWith("DELETE"));
    }

    @Test
    void testIdCardAndPassportOfSamePerson_accepted() throws Exception {
        final MobileApp app = new MobileApp(TWO_DOCUMENTS);
        app.initIdentityVerification();

        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));
        app.verify(DocumentType.ID_CARD, SESSION_ID);
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);

        // passport without DG11: names only in the MRZ, transliterated (Æ -> AE) and without diacritics
        READID_BACKEND.reset();
        READID_BACKEND.serveSession(passport(app.processId, "DERRIKSEN JANSEN", "TIMO RENE HAERMANUS", "19950816"));
        app.verify(DocumentType.PASSPORT, PASSPORT_SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(ACCEPTED, ACCEPTED);
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
    }

    @Test
    void testIdCardAndPassportOfDifferentPersons_rejected() throws Exception {
        final MobileApp app = new MobileApp(TWO_DOCUMENTS);
        app.initIdentityVerification();

        READID_BACKEND.serveSession(session(SESSION_ID, app.processId));
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        READID_BACKEND.reset();
        READID_BACKEND.serveSession(passport(app.processId, "DOE", "JANE", "19800101"));
        app.verify(DocumentType.PASSPORT, PASSPORT_SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).contains(REJECTED);
        assertThat(app.phase()).isNotEqualTo(PRESENCE_CHECK);
    }

    private void assertRejected(final MobileApp app, final String... codes) throws Exception {
        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactly(REJECTED);
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);
        assertThat(verificationResult(app.processId)).contains(codes);
        assertThat(faceImageCount(app.processId)).isZero();
        final String stored = String.join("|", documentResultColumns("extracted_data", app.processId))
                + "|" + verificationResult(app.processId)
                + "|" + jdbcTemplate.queryForObject("""
                select concat(d.reject_reason, '|', d.error_detail) from es_document_verification d
                join es_identity_verification i on i.id = d.identity_verification_id
                where i.process_id = ?""", String.class, app.processId);
        assertThat(stored).as("no personal data stored").doesNotContainIgnoringCase("AX66K69P2")
                .doesNotContainIgnoringCase("rriksen").doesNotContainIgnoringCase("timo").doesNotContain("1995");
    }

    private String extractedData(final String processId) {
        return documentResultColumns("extracted_data", processId).get(0);
    }

    private String verificationResult(final String processId) {
        return documentResultColumns("verification_result", processId).get(0);
    }

    private List<String> documentResultColumns(final String column, final String processId) {
        return jdbcTemplate.queryForList("""
                select r.%s from es_document_result r
                join es_document_verification d on d.id = r.document_verification_id
                join es_identity_verification i on i.id = d.identity_verification_id
                where i.process_id = ?""".formatted(column), String.class, processId);
    }

    private String errorDetail(final String processId) {
        return jdbcTemplate.queryForObject("""
                select d.error_detail from es_document_verification d
                join es_identity_verification i on i.id = d.identity_verification_id
                where i.process_id = ?""", String.class, processId);
    }

    private int faceImageCount(final String processId) {
        return jdbcTemplate.queryForObject("""
                select count(*) from es_processed_document_data p
                join es_document_verification d on d.id = p.document_verification_id
                join es_identity_verification i on i.id = d.identity_verification_id
                where i.process_id = ?""", Integer.class, processId);
    }

    private static ObjectNode session(final String sessionId, final String processId) {
        final String json = new String(resource("readid/nfc-session-specimen.json"), StandardCharsets.UTF_8)
                .replace("SESSION_ID", sessionId)
                .replace("PROCESS_ID", processId);
        return (ObjectNode) JsonMapper.shared().readTree(json);
    }

    /**
     * Passport session without DG11, the names only in the MRZ.
     */
    private static ObjectNode passport(final String processId, final String surname, final String givenNames, final String dateOfBirth) {
        final ObjectNode session = session(PASSPORT_SESSION_ID, processId);
        withoutDatagroup(session, 11);
        document(session)
                .put("documentCode", "P")
                .put("documentNumber", "NXC5PL7R4")
                .put("primaryIdentifier", surname)
                .put("secondaryIdentifier", givenNames)
                .put("dateOfBirthWithCentury", dateOfBirth)
                .remove("nameOfHolder");
        return session;
    }

    /**
     * Removes the data group as if it was not read from the chip.
     */
    private static void withoutDatagroup(final ObjectNode session, final int datagroup) {
        removeIf((ArrayNode) nfc(session).get("data"), item -> item.path("datagroup").asString().equals("EF_DG" + datagroup));
        removeIf((ArrayNode) verification(session).get("hashResults"), item -> item.path("dataGroup").intValue() == datagroup);
        removeIf((ArrayNode) document(session).get("datagroupNumbers"), item -> item.intValue() == datagroup);
    }

    private static void removeIf(final ArrayNode array, final Predicate<JsonNode> predicate) {
        for (int i = array.size() - 1; i >= 0; i--) {
            if (predicate.test(array.get(i))) {
                array.remove(i);
            }
        }
    }

    private static ObjectNode document(final ObjectNode session) {
        return (ObjectNode) session.get("documentContent");
    }

    private static ObjectNode consolidated(final ObjectNode session) {
        return (ObjectNode) session.get("consolidatedIdentityData");
    }

    private static ObjectNode nfc(final ObjectNode session) {
        return (ObjectNode) session.get("nfcSession");
    }

    private static ObjectNode verification(final ObjectNode session) {
        return (ObjectNode) nfc(session).get("verificationStatus");
    }

    private static ObjectNode accessControl(final ObjectNode session) {
        return (ObjectNode) nfc(session).get("accessControlStatus");
    }

    private static MockResponse status(final int code) {
        return new MockResponse().setResponseCode(code);
    }

    private static byte[] resource(final String path) {
        try {
            return new ClassPathResource(path).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Variant of the specimen session.
     *
     * @param name scenario name
     * @param type document type requested by the app
     * @param change change of the specimen session
     * @param expected expected reject codes or extracted data
     */
    record SessionCase(String name, DocumentType type, Consumer<ObjectNode> change, String... expected) {

        ObjectNode session(final String processId) {
            final ObjectNode session = ReadIdNfcEndToEndIntTest.session(SESSION_ID, processId);
            change.accept(session);
            return session;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * Mobile app calling the onboarding REST service, PowerAuth signature and encryption already verified.
     */
    private final class MobileApp {

        private final String processId;
        private final String activationId;
        private final PowerAuthApiAuthenticationImpl authentication = new PowerAuthApiAuthenticationImpl();

        private MobileApp(final long processConfigId) {
            final int number = PROCESS_COUNTER.incrementAndGet();
            this.processId = "e2e-p" + number;
            this.activationId = "e2e-a" + number;
            final String userId = "e2e-u" + number;
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbcTemplate.update("""
                    insert into es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
                    values (?, '{}', ?, ?, 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), ?)""", processId, userId, activationId, processConfigId));
            final PowerAuthActivationImpl activation = new PowerAuthActivationImpl();
            activation.setActivationId(activationId);
            activation.setUserId(userId);
            authentication.setActivationContext(activation);
        }

        void initIdentityVerification() throws Exception {
            final IdentityVerificationInitRequest request = new IdentityVerificationInitRequest();
            request.setProcessId(processId);
            restService.initializeIdentityVerification(request, authentication);
        }

        IdentityVerificationPhase phase() throws Exception {
            final IdentityVerificationStatusResponse response =
                    restService.checkIdentityVerificationStatus(new IdentityVerificationStatusRequest(), authentication).getResponseObject();
            return response.getIdentityVerificationPhase();
        }

        Map<String, String> initSdk() throws Exception {
            final DocumentVerificationSdkInitRequest request = new DocumentVerificationSdkInitRequest();
            request.setProcessId(processId);
            return restService.initVerificationSdk(request, encryptionContext(), authentication).getResponseObject().getAttributes();
        }

        void verify(final DocumentType type, final String providerSessionId) throws Exception {
            restService.verifyDocument(DocumentVerifyRequest.builder().processId(processId).type(type).providerSessionId(providerSessionId).build(),
                    encryptionContext(), authentication);
        }

        List<DocumentMetadataResponseDto> documents() throws Exception {
            final DocumentStatusRequest request = new DocumentStatusRequest();
            request.setProcessId(processId);
            return restService.checkDocumentStatus(request, authentication).getResponseObject().getDocuments();
        }

        void initPresenceCheck() throws Exception {
            final PresenceCheckInitRequest request = new PresenceCheckInitRequest();
            request.setProcessId(processId);
            restService.initPresenceCheck(request, encryptionContext(), authentication);
        }

        private EncryptionContext encryptionContext() {
            return new EncryptionContext(null, activationId, null, null, null);
        }
    }

    /**
     * Mock ReadID backend recording calls as {@code METHOD path token}, the last configured response of a call repeats.
     * Tokens are numbered across tests, the provider caches them.
     */
    private static final class ReadIdBackend extends Dispatcher implements AutoCloseable {

        private final MockWebServer server = new MockWebServer();
        private final Map<String, Deque<MockResponse>> responses = new LinkedHashMap<>();
        private final List<String> calls = new ArrayList<>();
        private int tokenCount;

        private ReadIdBackend() {
            server.setDispatcher(this);
            try {
                server.start();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        String baseUrl() {
            return "http://localhost:" + server.getPort();
        }

        synchronized void reset() {
            responses.clear();
            calls.clear();
        }

        synchronized void respond(final String call, final MockResponse... mockResponses) {
            responses.put(call, new ArrayDeque<>(List.of(mockResponses)));
        }

        void serveSession(final ObjectNode... sessions) {
            respond("POST /finish", status(200));
            respond("GET Sessions(", Arrays.stream(sessions).map(it -> json(it.toString())).toArray(MockResponse[]::new));
            respond("GET /faceImage/0", status(200).setHeader("Content-Type", "image/jpeg").setBody(new Buffer().write(FACE_IMAGE)));
            respond("DELETE Sessions(", status(200));
        }

        synchronized List<String> calls() {
            return List.copyOf(calls);
        }

        @Override
        public synchronized MockResponse dispatch(final RecordedRequest request) {
            final String accessKey = request.getHeader("X-Innovalor-Authorization");
            if (accessKey != null) {
                final String token = (SERVER_ACCESS_KEY.equals(accessKey) ? "server-token-" : "sdk-token-") + ++tokenCount;
                return json("""
                        {"access_token":"%s","token_type":"bearer","expires_in":604800}""".formatted(token));
            }
            final String path = URLDecoder.decode(String.valueOf(request.getPath()), StandardCharsets.UTF_8).replaceFirst("\\?.*", "");
            final String token = String.valueOf(request.getHeader("Authorization")).replaceFirst("^Bearer ", "");
            calls.add(request.getMethod() + " " + path.replaceFirst("^/odata/v1/ODataServlet/", "") + " " + token);
            return responses.entrySet().stream()
                    .filter(it -> {
                        final String[] key = it.getKey().split(" ", 2);
                        return key[0].equals(request.getMethod()) && path.contains(key[1]);
                    })
                    .map(it -> it.getValue().size() > 1 ? it.getValue().poll() : it.getValue().peek())
                    .findFirst()
                    .orElse(status(500));
        }

        @Override
        public void close() throws IOException {
            server.shutdown();
        }

        static MockResponse json(final String body) {
            return status(200).setHeader("Content-Type", "application/json").setBody(body);
        }
    }
}
