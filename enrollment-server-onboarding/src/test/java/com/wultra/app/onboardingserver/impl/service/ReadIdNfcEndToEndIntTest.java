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
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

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
        "enrollment-server-onboarding.document-verification.readid.restClientConfig.baseUrl=https://readid.example",
        "enrollment-server-onboarding.document-verification.readid.serverAccessKey=" + ReadIdNfcEndToEndIntTest.SERVER_ACCESS_KEY,
        "enrollment-server-onboarding.document-verification.readid.sdkAccessKey=" + ReadIdNfcEndToEndIntTest.SDK_ACCESS_KEY,
        "enrollment-server-onboarding.document-verification.readid.deniedIssuingCountries=DEU"
})
class ReadIdNfcEndToEndIntTest {

    static final String SERVER_ACCESS_KEY = "server-key-e2e-4d1a";
    static final String SDK_ACCESS_KEY = "sdk-key-e2e-8c2f";

    private static final ReadIdBackend READID_BACKEND = new ReadIdBackend();
    private static final String SESSION_ID = "3b9e6f21-7c4d-4a8e-b1f5-9d2c0e7a4b68";
    private static final String SECOND_SESSION_ID = "0f6d3c2a-5b7e-4c1d-9a8f-2e4b6d8c0a13";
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
                "GET Sessions('" + SESSION_ID + "') server-token",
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

    @Test
    void testRejectedSession_retryWithNewScanAccepted() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        final ObjectNode chipAuthenticationFailed = session(SESSION_ID, app.processId);
        verification(chipAuthenticationFailed).put("AA", "PRESENT_FAILED");
        READID_BACKEND.serveSession(chipAuthenticationFailed);

        app.initIdentityVerification();
        app.verify(DocumentType.ID_CARD, SESSION_ID);

        assertThat(app.documents()).singleElement().satisfies(document -> {
            assertThat(document.getStatus()).isEqualTo(REJECTED);
            assertThat(document.getErrors()).containsExactly("Error verifying the document.");
        });
        assertThat(app.phase()).isEqualTo(DOCUMENT_UPLOAD);

        READID_BACKEND.reset();
        READID_BACKEND.serveSession(session(SECOND_SESSION_ID, app.processId));
        app.verify(DocumentType.ID_CARD, SECOND_SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).containsExactlyInAnyOrder(REJECTED, ACCEPTED);
        assertThat(app.phase()).isEqualTo(PRESENCE_CHECK);
    }

    /**
     * The user cancelled the scan (NOT_STARTED): the session is kept for a retry.
     */
    @Test
    void testUnfinishedSession_failedAndKept_retryAccepted() throws Exception {
        final MobileApp app = new MobileApp(ONE_DOCUMENT);
        final ObjectNode session = session(SESSION_ID, app.processId);
        READID_BACKEND.serveSession(session.deepCopy().put("finish", "NOT_STARTED"));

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
        app.verify(DocumentType.PASSPORT, SECOND_SESSION_ID);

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
        app.verify(DocumentType.PASSPORT, SECOND_SESSION_ID);

        assertThat(app.documents()).extracting(DocumentMetadataResponseDto::getStatus).contains(REJECTED);
        assertThat(app.phase()).isNotEqualTo(PRESENCE_CHECK);
    }

    private String extractedData(final String processId) {
        return documentResultColumns("extracted_data", processId).get(0);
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
        final ObjectNode session = session(SECOND_SESSION_ID, processId);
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

    private static ObjectNode nfc(final ObjectNode session) {
        return (ObjectNode) session.get("nfcSession");
    }

    private static ObjectNode verification(final ObjectNode session) {
        return (ObjectNode) nfc(session).get("verificationStatus");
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
            final String path = URLDecoder.decode(Objects.requireNonNull(request.getPath()), StandardCharsets.UTF_8).replaceFirst("\\?.*", "");
            final String token = Objects.requireNonNull(request.getHeader("Authorization")).replaceFirst("^Bearer ", "");
            calls.add(request.getMethod() + " " + path.replaceFirst("^/odata/v1/ODataServlet/", "") + " " + token);
            final Deque<MockResponse> queue = responses.entrySet().stream()
                    .filter(it -> {
                        final String[] key = it.getKey().split(" ", 2);
                        return key[0].equals(request.getMethod()) && path.contains(key[1]);
                    })
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
            if (queue == null) {
                return status(500);
            }
            return queue.size() > 1 ? queue.poll() : queue.peek();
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
