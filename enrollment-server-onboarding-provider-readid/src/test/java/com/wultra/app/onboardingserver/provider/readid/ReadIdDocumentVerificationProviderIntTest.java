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

import com.wultra.app.enrollmentserver.model.enumeration.DocumentProcessingPhase;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentStatus;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentVerificationStatus;
import com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationPhase;
import com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationStatus;
import com.wultra.app.enrollmentserver.model.enumeration.ProcessedDocumentDataType;
import com.wultra.app.enrollmentserver.model.integration.DocumentSubmitResult;
import com.wultra.app.enrollmentserver.model.integration.DocumentVerificationDetail;
import com.wultra.app.enrollmentserver.model.integration.DocumentsSubmitResult;
import com.wultra.app.enrollmentserver.model.integration.DocumentsVerificationResult;
import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.enrollmentserver.model.integration.SubmittedDocument;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.common.database.DocumentResultRepository;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.IdentityVerificationRepository;
import com.wultra.app.onboardingserver.common.database.ProcessedDocumentDataRepository;
import com.wultra.app.onboardingserver.common.database.entity.DocumentExtractedDataValue;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.IdentityVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.ProcessedDocumentDataEntity;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SDK_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.SERVER_ACCESS_KEY;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.json;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.status;
import static com.wultra.app.onboardingserver.provider.readid.MockReadIdServer.tokenValue;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.FACE_IMAGE_MISMATCH;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.FACE_IMAGE_UNSUPPORTED_FORMAT;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.PROVIDER_SESSION_REQUIRED;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.READID_INVALID_RESPONSE;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.READID_SESSION_BUSY;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.READID_UNAVAILABLE;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdDocumentVerificationProvider.SESSION_NOT_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test of the ReadID document verification provider against a mock ReadID server and an H2 database.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@SpringBootTest(classes = EnrollmentServerTestApplication.class)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        ReadIdDocumentVerificationProviderIntTest.PREFIX + "serverAccessKey=" + SERVER_ACCESS_KEY,
        ReadIdDocumentVerificationProviderIntTest.PREFIX + "sdkAccessKey=" + SDK_ACCESS_KEY
})
class ReadIdDocumentVerificationProviderIntTest {

    static final String PREFIX = "enrollment-server-onboarding.document-verification.readid.";

    private static final MockReadIdServer SERVER = startServer();
    private static final String SESSION_ID = "e5eb13ff-babd-428d-a9fb-ac537f5165c3";
    private static final String PROCESS_ID = "6946";
    private static final byte[] FACE_IMAGE = jpeg(300, 400);

    @TestBean(name = "readIdRestClient")
    private RestClient readIdRestClient;

    @TestBean(name = "readIdClock")
    private Clock readIdClock;

    @Autowired
    private ReadIdDocumentVerificationProvider provider;

    @Autowired
    @Qualifier("readIdServerTokenProvider")
    private ReadIdTokenProvider serverTokenProvider;

    @Autowired
    @Qualifier("readIdSdkTokenProvider")
    private ReadIdTokenProvider sdkTokenProvider;

    @Autowired
    private ProcessedDocumentDataRepository processedDocumentDataRepository;

    @Autowired
    private DocumentVerificationRepository documentVerificationRepository;

    @Autowired
    private DocumentResultRepository documentResultRepository;

    @Autowired
    private IdentityVerificationRepository identityVerificationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    static RestClient readIdRestClient() {
        final ReadIdConfigProperties properties = new ReadIdConfigProperties();
        properties.getRestClientConfig().setBaseUrl(SERVER.baseUrl());
        try {
            return new ReadIdConfig().readIdRestClient(properties);
        } catch (RestClientException e) {
            throw new IllegalStateException(e);
        }
    }

    static Clock readIdClock() {
        return Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
    }

    @BeforeEach
    void setUp() {
        SERVER.reset();
        serverTokenProvider.invalidate();
        sdkTokenProvider.invalidate();
    }

    @AfterEach
    void tearDown() {
        documentResultRepository.deleteAll();
        documentVerificationRepository.deleteAll();
        identityVerificationRepository.deleteAll();
        processedDocumentDataRepository.deleteAll();
    }

    @AfterAll
    static void stopServer() throws IOException {
        SERVER.close();
    }

    @Test
    void acceptedSessionStoresFaceImageAndExtractedData() {
        respondWithSession(ReadIdTestSessions.ok());
        final String documentId = UUID.randomUUID().toString();

        final DocumentsSubmitResult submitResult = submit(document(documentId, DocumentType.ID_CARD, SESSION_ID.toUpperCase()));

        final DocumentSubmitResult result = singleResult(submitResult);
        assertThat(result.getDocumentId()).isEqualTo(documentId);
        assertThat(UUID.fromString(result.getUploadId())).isNotNull();
        assertThat(result.getRejectReason()).isNull();
        assertThat(result.getErrorDetail()).isNull();
        assertThat(evaluationCodes(result)).isEmpty();
        final DocumentExtractedDataValue extractedData = ReadIdTestSessions.MAPPER.readValue(result.getExtractedData(), DocumentExtractedDataValue.class);
        assertThat(extractedData.surname()).isEqualTo("D\u00e9rriksen J\u00e4nsen");
        assertThat(extractedData.dateOfBirth()).isEqualTo(LocalDate.of(1995, 8, 16));
        assertThat(submitResult.getAuditData()).containsOnlyKeys(DocumentType.ID_CARD);

        final ProcessedDocumentDataEntity photo = processedDocumentDataRepository.findById(submitResult.getExtractedPhotoId()).orElseThrow();
        assertThat(photo.getDataType()).isEqualTo(ProcessedDocumentDataType.FACE_IMAGE);
        assertThat(photo.getDocumentVerificationId()).isEqualTo(documentId);
        assertThat(photo.getData()).isEqualTo(FACE_IMAGE);

        assertThat(apiRequest("POST", "/finish").getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SDK_ACCESS_KEY, 1));
        assertThat(apiRequest("GET", "Sessions(").getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        final RecordedRequest faceImageRequest = apiRequest("GET", "/faceImage/0");
        assertThat(faceImageRequest.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        assertThat(faceImageRequest.getHeader("Accept")).isEqualTo("image/jpeg");
        assertThat(faceImageRequest.getPath()).contains(SESSION_ID);
    }

    @Test
    void acceptedSessionIsDeletedAfterCommit() {
        respondWithSession(ReadIdTestSessions.ok());

        final DocumentsSubmitResult submitResult = new TransactionTemplate(transactionManager).execute(status -> {
            final DocumentsSubmitResult inTransaction = provider.submitDocuments(new OwnerId(), List.of(processDocument(SESSION_ID)));
            assertThat(deleteRequests()).isEmpty();
            return inTransaction;
        });

        assertThat(submitResult.getExtractedPhotoId()).isNotNull();
        assertThat(deleteRequests()).singleElement().satisfies(it -> {
            assertThat(it.getPath()).isEqualTo("/odata/v1/ODataServlet/Sessions('" + SESSION_ID + "')");
            assertThat(it.getHeader("Authorization")).isEqualTo("Bearer " + tokenValue(SERVER_ACCESS_KEY, 1));
        });
    }

    @Test
    void rejectedSessionOfTheProcessIsDeletedAfterCommit() {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("GET", "/faceImage/", status(422));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertRejected(singleResult(submitResult), FACE_IMAGE_UNSUPPORTED_FORMAT);
        assertThat(deleteRequests()).hasSize(1);
    }

    @Test
    void sessionIsNotDeletedOnRollback() {
        respondWithSession(ReadIdTestSessions.ok());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            provider.submitDocuments(new OwnerId(), List.of(processDocument(SESSION_ID)));
            status.setRollbackOnly();
        });

        assertThat(processedDocumentDataRepository.count()).isZero();
        assertThat(deleteRequests()).isEmpty();
    }

    @Test
    void sessionIsNotDeletedWithoutTransaction() {
        respondWithSession(ReadIdTestSessions.ok());

        final DocumentsSubmitResult submitResult = provider.submitDocuments(new OwnerId(), List.of(processDocument(SESSION_ID)));

        assertThat(submitResult.getExtractedPhotoId()).isNotNull();
        assertThat(deleteRequests()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("deleteFailures")
    void failedDeletionDoesNotAffectTheCommittedResult(final MockResponse deleteResponse) {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("DELETE", "Sessions(", deleteResponse);

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        final DocumentSubmitResult result = singleResult(submitResult);
        assertThat(result.getErrorDetail()).isNull();
        assertThat(result.getRejectReason()).isNull();
        assertThat(processedDocumentDataRepository.findById(submitResult.getExtractedPhotoId())).isPresent();
        assertThat(deleteRequests()).hasSize(1);
    }

    static Stream<MockResponse> deleteFailures() {
        return Stream.of(
                status(500),
                status(404),
                status(401),
                new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    }

    @Test
    void sessionOfAnotherProcessIsRejectedWithoutFaceImage() {
        respondWithSession(ReadIdTestSessions.ok());

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID), "another-process");

        final DocumentSubmitResult result = singleResult(submitResult);
        assertRejected(result, ReadIdSessionEvaluator.OPAQUE_ID_MISMATCH);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(processedDocumentDataRepository.count()).isZero();
        assertThat(SERVER.apiRequests()).noneMatch(it -> String.valueOf(it.getPath()).contains("/faceImage/"));
        assertThat(apiRequests("POST", "/finish")).isEmpty();
        assertThat(deleteRequests()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("unknownSessionResponses")
    void unknownSessionIsRejected(final String method, final String path, final int status) {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond(method, path, json(status, "{}"));

        final DocumentSubmitResult result = singleResult(submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID)));

        assertRejected(result, SESSION_NOT_FOUND);
        assertThat(processedDocumentDataRepository.count()).isZero();
        assertThat(deleteRequests()).isEmpty();
    }

    static Stream<Arguments> unknownSessionResponses() {
        return Stream.of(
                Arguments.of("POST", "/finish", 404),
                Arguments.of("POST", "/finish", 403),
                Arguments.of("GET", "Sessions(", 404),
                Arguments.of("GET", "Sessions(", 403));
    }

    @Test
    void busySessionIsReadAgainAndAccepted() {
        final ObjectNode busy = ReadIdTestSessions.ok();
        ReadIdTestSessions.set(busy, "/finish", "BUSY");
        respondWithSession(busy, busy, ReadIdTestSessions.ok());

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertThat(singleResult(submitResult).getErrorDetail()).isNull();
        assertThat(submitResult.getExtractedPhotoId()).isNotNull();
        assertThat(apiRequests("GET", "Sessions(")).hasSize(3);
    }

    @Test
    void sessionStillBusyAfterOneReReadFails() {
        final ObjectNode busy = ReadIdTestSessions.ok();
        ReadIdTestSessions.set(busy, "/finish", "BUSY");
        respondWithSession(busy);

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertFailed(singleResult(submitResult), READID_SESSION_BUSY);
        assertThat(apiRequests("GET", "Sessions(")).hasSize(3);
        assertThat(apiRequests("GET", "/faceImage/")).isEmpty();
        assertThat(processedDocumentDataRepository.count()).isZero();
        assertThat(deleteRequests()).isEmpty();
    }

    @Test
    void unfinishedSessionIsRetryableAndKept() {
        final ObjectNode unfinished = ReadIdTestSessions.ok();
        ReadIdTestSessions.remove(unfinished, "/finish");
        respondWithSession(unfinished);

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        final DocumentSubmitResult result = singleResult(submitResult);
        assertThat(result.getErrorDetail()).isEqualTo(ReadIdSessionEvaluator.SESSION_NOT_FINISHED);
        assertThat(result.getRejectReason()).isNull();
        assertThat(result.getExtractedData()).isEqualTo("{}");
        assertThat(evaluationCodes(result)).containsExactly(ReadIdSessionEvaluator.SESSION_NOT_FINISHED);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(apiRequests("GET", "/faceImage/")).isEmpty();
        assertThat(deleteRequests()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("unavailableResponses")
    void unavailableReadIdFailsTheDocument(final String method, final String path, final MockResponse response) {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond(method, path, response);

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertFailed(singleResult(submitResult), READID_UNAVAILABLE);
        assertThat(processedDocumentDataRepository.count()).isZero();
        assertThat(deleteRequests()).isEmpty();
    }

    static Stream<Arguments> unavailableResponses() {
        return Stream.of(
                Arguments.of("POST", "/finish", status(401)),
                Arguments.of("GET", "Sessions(", status(429)),
                Arguments.of("GET", "Sessions(", status(503)),
                Arguments.of("GET", "/faceImage/", status(500)),
                Arguments.of("POST", "/finish", new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)));
    }

    @Test
    void emptyFaceImageFailsTheDocument() {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("GET", "/faceImage/", status(200).setHeader("Content-Type", "image/jpeg"));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertFailed(singleResult(submitResult), READID_INVALID_RESPONSE);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(processedDocumentDataRepository.count()).isZero();
    }

    @Test
    void unsupportedFaceImageRejectsTheDocument() {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("GET", "/faceImage/", status(422));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertRejected(singleResult(submitResult), FACE_IMAGE_UNSUPPORTED_FORMAT);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(processedDocumentDataRepository.count()).isZero();
    }

    @Test
    void undecodableFaceImageRejectsTheDocument() {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("GET", "/faceImage/", faceImage("not an image".getBytes(StandardCharsets.US_ASCII)));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertRejected(singleResult(submitResult), FACE_IMAGE_UNSUPPORTED_FORMAT);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(processedDocumentDataRepository.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"301, 400", "300, 399"})
    void faceImageOfAnotherSizeRejectsTheDocument(final int width, final int height) {
        respondWithSession(ReadIdTestSessions.ok());
        SERVER.respond("GET", "/faceImage/", faceImage(jpeg(width, height)));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertRejected(singleResult(submitResult), FACE_IMAGE_MISMATCH);
        assertThat(submitResult.getExtractedPhotoId()).isNull();
        assertThat(processedDocumentDataRepository.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]"})
    void invalidSessionResponseFailsTheDocument(final String body) {
        SERVER.respond("POST", "/finish", json(200, "{}"));
        SERVER.respond("GET", "Sessions(", json(200, body));

        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID));

        assertFailed(singleResult(submitResult), READID_INVALID_RESPONSE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void documentWithoutProviderSessionIsRejected(final String providerSessionId) {
        final String documentId = UUID.randomUUID().toString();

        final DocumentSubmitResult result = singleResult(submit(document(documentId, DocumentType.ID_CARD, providerSessionId)));

        assertThat(result.getDocumentId()).isEqualTo(documentId);
        assertRejected(result, PROVIDER_SESSION_REQUIRED);
        assertThat(SERVER.requests()).isEmpty();
    }

    @Test
    void twoDocumentsAreEachRejected() {
        final DocumentsSubmitResult submitResult = submit(List.of(
                document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID),
                document(UUID.randomUUID().toString(), DocumentType.PASSPORT, SESSION_ID)), PROCESS_ID);

        assertThat(submitResult.getResults()).hasSize(2)
                .allSatisfy(result -> assertRejected(result, PROVIDER_SESSION_REQUIRED));
        assertThat(SERVER.requests()).isEmpty();
    }

    @Test
    void nonUuidSessionIdIsRejectedWithoutHttpCall() {
        final DocumentSubmitResult result = singleResult(submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, "../sessions/x")));

        assertRejected(result, SESSION_NOT_FOUND);
        assertThat(SERVER.requests()).isEmpty();
    }

    @Test
    void verifyDocumentsReturnsStoredResult() {
        final DocumentSubmitResult submitted = acceptedSubmit(ReadIdTestSessions.ok(), DocumentType.ID_CARD);
        store(submitted, DocumentType.ID_CARD);

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), List.of(submitted.getUploadId()));

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.ACCEPTED);
        assertThat(result.getVerificationId()).isNotBlank();
        assertThat(result.getResults()).singleElement().satisfies(it -> {
            assertThat(it.getUploadId()).isEqualTo(submitted.getUploadId());
            assertThat(it.getVerificationResult()).isEqualTo(submitted.getValidationResult());
            assertThat(it.getExtractedData()).isEqualTo(submitted.getExtractedData());
            assertThat(it.getVerificationScore()).isEqualTo(10);
        });
    }

    @Test
    void verifyDocumentsWithUnknownUploadIdFails() {
        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), List.of(UUID.randomUUID().toString()));

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.FAILED);
        assertThat(result.getErrorDetail()).isEqualTo(READID_INVALID_RESPONSE);
        assertThat(result.getResults()).isEmpty();
        assertThat(result.getVerificationId()).isNotBlank();
    }

    @Test
    void verifyDocumentsRejectsDocumentsOfDifferentPersons() {
        final List<String> uploadIds = storeIdCardAndPassportOfDifferentPersons();

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.REJECTED);
        assertThat(result.getRejectReason()).isEqualTo("Document data crosscheck failed for fields: [firstName, lastName, dateOfBirth]");
        assertThat(result.getResults()).hasSize(2);
    }

    @Test
    void verifyDocumentsRejectsDocumentsWithoutDateOfBirth() {
        final List<String> uploadIds = storeIdCardAndPassportOfSamePerson("NOVAK, ALEXANDRA", "NOVAK, ALEXANDRA", session -> {
            ReadIdTestSessions.remove(session, "/documentContent/dateOfBirthWithCentury");
            ReadIdTestSessions.remove(session, "/documentContent/interpretedDateOfBirth");
        });

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.REJECTED);
        assertThat(result.getRejectReason()).isEqualTo("Document data crosscheck failed for fields: [dateOfBirth]");
    }

    @Test
    void verifyDocumentsRejectsBatchWithMissingExtractedData() {
        final List<String> uploadIds = storeIdCardAndPassportWithoutResult();

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.REJECTED);
        assertThat(result.getRejectReason()).isEqualTo(ReadIdDocumentVerificationProvider.EXTRACTED_DATA_MISSING_REASON);
        assertThat(result.getResults()).hasSize(2);
    }

    @Test
    void verifyDocumentsAcceptsSingleDocumentWithMissingExtractedData() {
        final String uploadId = UUID.randomUUID().toString();
        storeWithoutResult(identityVerificationRepository.save(identityVerification()), uploadId, DocumentType.PASSPORT);

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), List.of(uploadId));

        assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.ACCEPTED);
        assertThat(result.getResults()).singleElement().satisfies(it -> assertThat(it.getExtractedData()).isNull());
    }

    /**
     * Names from the authenticated DG11 are never truncated, so they must match after normalization even when they
     * fill the 30-character TD1 name field.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "NOVAK, ALEXANDRA KATERINA MARI | NOVAKOVA, ALEXANDRA KATERINA MARI  | REJECTED | Document data crosscheck failed for fields: [lastName]",
            "NOVAK, ALEXANDRA KATERINA MARI | NOVAK, ALEXANDRA KATERINA MARIE    | REJECTED | Document data crosscheck failed for fields: [firstName]"
    })
    void verifyDocumentsDoesNotTruncateHolderNames(final String firstHolder, final String secondHolder,
                                                                final DocumentVerificationStatus expected, final String expectedReason) {
        final List<String> uploadIds = storeIdCardAndPassportOfSamePerson(firstHolder, secondHolder);

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(expected);
        assertThat(result.getRejectReason()).isEqualTo(expectedReason);
    }

    /**
     * The MRZ truncates the end of the name field, so a name taken from the MRZ may be a prefix of the full DG11 name,
     * but only its last name component.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ALEXANDRA<KATERINA<MARI  | NOVAK | NOVAK, ALEXANDRA KATERINA MARIE | ACCEPTED |",
            "ALEXANDRA<KATERINA<MARY  | NOVAK | NOVAK, ALEXANDRA KATERINA MARIE | REJECTED | Document data crosscheck failed for fields: [firstName]",
            "ALEXANDRA<KATERINA<MARI  | NOVA  | NOVAK, ALEXANDRA KATERINA MARIE | REJECTED | Document data crosscheck failed for fields: [firstName, lastName]"
    })
    void verifyDocumentsAllowsTruncationOfMrzNameOnly(final String mrzGivenNames, final String mrzSurname, final String holder,
                                                      final DocumentVerificationStatus expected, final String expectedReason) {
        final List<String> uploadIds = storeIdCardAndPassportOfSamePerson(holder, holder, session -> {
            ReadIdTestSessions.remove(session, "/documentContent/nameOfHolder");
            ReadIdTestSessions.set(session, "/documentContent/primaryIdentifier", mrzSurname);
            ReadIdTestSessions.set(session, "/documentContent/secondaryIdentifier", mrzGivenNames);
        }, session -> { });

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(expected);
        assertThat(result.getRejectReason()).isEqualTo(expectedReason);
    }

    /**
     * A person may have a surname only. The given names match when no document has any.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ERIKSSON                       | ERIKSSON                            | ACCEPTED |",
            "ERIKSSON                       | ERIKSSON, ANNA                      | REJECTED | Document data crosscheck failed for fields: [firstName]",
            "WOLFESCHLEGELSTEINHAUSENBERGER | WOLFESCHLEGELSTEINHAUSENBERGERDORFF | REJECTED | Document data crosscheck failed for fields: [lastName]"
    })
    void verifyDocumentsComparesHolderWithoutGivenNames(final String idCardHolder, final String passportHolder,
                                                        final DocumentVerificationStatus expected, final String expectedReason) {
        final List<String> uploadIds = storeIdCardAndPassportOfSamePerson(idCardHolder, passportHolder);

        final DocumentsVerificationResult result = provider.verifyDocuments(new OwnerId(), uploadIds);

        assertThat(result.getStatus()).isEqualTo(expected);
        assertThat(result.getRejectReason()).isEqualTo(expectedReason);
    }

    @Nested
    @TestPropertySource(properties = PREFIX + "deleteSessionEnabled=false")
    class DeleteSessionDisabled {

        @Autowired
        private ReadIdDocumentVerificationProvider providerWithoutDeletion;

        @Test
        void acceptedSessionIsNotDeleted() {
            respondWithSession(ReadIdTestSessions.ok());

            final DocumentsSubmitResult submitResult = new TransactionTemplate(transactionManager)
                    .execute(status -> providerWithoutDeletion.submitDocuments(new OwnerId(), List.of(processDocument(SESSION_ID))));

            assertThat(submitResult.getExtractedPhotoId()).isNotNull();
            assertThat(deleteRequests()).isEmpty();
        }
    }

    @Nested
    @TestPropertySource(properties = PREFIX + "extractedDataCheckEnabled=false")
    class ExtractedDataCheckDisabled {

        @Autowired
        private ReadIdDocumentVerificationProvider providerWithoutCheck;

        @Test
        void verifyDocumentsAcceptsDocumentsOfDifferentPersons() {
            final List<String> uploadIds = storeIdCardAndPassportOfDifferentPersons();

            final DocumentsVerificationResult result = providerWithoutCheck.verifyDocuments(new OwnerId(), uploadIds);

            assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.ACCEPTED);
            assertThat(result.getRejectReason()).isNull();
        }

        @Test
        void verifyDocumentsAcceptsBatchWithMissingExtractedData() {
            final List<String> uploadIds = storeIdCardAndPassportWithoutResult();

            final DocumentsVerificationResult result = providerWithoutCheck.verifyDocuments(new OwnerId(), uploadIds);

            assertThat(result.getStatus()).isEqualTo(DocumentVerificationStatus.ACCEPTED);
        }
    }

    @Test
    void getPhotoReturnsStoredFaceImage() throws Exception {
        final DocumentsSubmitResult submitResult = submitAccepted(ReadIdTestSessions.ok(), DocumentType.ID_CARD);

        final Image photo = provider.getPhoto(submitResult.getExtractedPhotoId());

        assertThat(photo.getFilename()).isEqualTo("FaceImage.jpg");
        assertThat(photo.getData()).isEqualTo(FACE_IMAGE);
    }

    @Test
    void getPhotoOfUnknownIdThrows() {
        assertThatThrownBy(() -> provider.getPhoto(UUID.randomUUID().toString()))
                .isInstanceOf(DocumentVerificationException.class)
                .hasMessage("Photo not found");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"not json", "{\"evaluation\":{\"failedChecks\":\"x\"}}", "{\"status\":\"REJECTED\",\"reasons\":[\"BLUR\"]}"})
    void evaluateDetailsIgnoresMissingOrForeignResult(final String verificationResult) {
        assertThat(provider.evaluateDetails(verificationResult)).isEmpty();
    }

    @Test
    void evaluateDetailsAndRejectionReasonsReturnFailedCheckCodes() {
        respondWithSession(ReadIdTestSessions.ok());
        final DocumentSubmitResult submitted = singleResult(submit(document(UUID.randomUUID().toString(), DocumentType.ID_CARD, SESSION_ID), "another-process"));
        final DocumentResultEntity documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(submitted.getValidationResult());

        assertThat(provider.evaluateDetails(submitted.getValidationResult())).containsExactly(
                DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.PROVIDER, ReadIdSessionEvaluator.OPAQUE_ID_MISMATCH));
        assertThat(provider.parseRejectionReasons(documentResult)).containsExactly(ReadIdSessionEvaluator.OPAQUE_ID_MISMATCH);
    }

    private List<String> storeIdCardAndPassportOfDifferentPersons() {
        final DocumentSubmitResult idCard = acceptedSubmit(ReadIdTestSessions.ok(), DocumentType.ID_CARD);
        final DocumentSubmitResult passport = acceptedSubmit(ReadIdTestSessions.load("session-passport.json"), DocumentType.PASSPORT);
        final IdentityVerificationEntity identityVerification = identityVerificationRepository.save(identityVerification());
        store(identityVerification, idCard, DocumentType.ID_CARD);
        store(identityVerification, passport, DocumentType.PASSPORT);
        return List.of(idCard.getUploadId(), passport.getUploadId());
    }

    private List<String> storeIdCardAndPassportOfSamePerson(final String idCardHolder, final String passportHolder) {
        return storeIdCardAndPassportOfSamePerson(idCardHolder, passportHolder, session -> { });
    }

    private List<String> storeIdCardAndPassportOfSamePerson(final String idCardHolder, final String passportHolder,
                                                            final Consumer<ObjectNode> sessionCustomizer) {
        return storeIdCardAndPassportOfSamePerson(idCardHolder, passportHolder, sessionCustomizer, sessionCustomizer);
    }

    private List<String> storeIdCardAndPassportOfSamePerson(final String idCardHolder, final String passportHolder,
                                                            final Consumer<ObjectNode> idCardCustomizer,
                                                            final Consumer<ObjectNode> passportCustomizer) {
        // The MRZ given names are cleared, so that only the holder names define the given names.
        final ObjectNode idCardSession = ReadIdTestSessions.ok();
        ReadIdTestSessions.set(idCardSession, "/documentContent/nameOfHolder", idCardHolder);
        ReadIdTestSessions.set(idCardSession, "/documentContent/secondaryIdentifier", "");
        final ObjectNode passportSession = ReadIdTestSessions.load("session-passport.json");
        ReadIdTestSessions.set(passportSession, "/documentContent/nameOfHolder", passportHolder);
        ReadIdTestSessions.set(passportSession, "/documentContent/secondaryIdentifier", "");
        ReadIdTestSessions.set(passportSession, "/documentContent/dateOfBirthWithCentury", "19950816");
        idCardCustomizer.accept(idCardSession);
        passportCustomizer.accept(passportSession);
        final DocumentSubmitResult idCard = acceptedSubmit(idCardSession, DocumentType.ID_CARD);
        final DocumentSubmitResult passport = acceptedSubmit(passportSession, DocumentType.PASSPORT);
        final IdentityVerificationEntity identityVerification = identityVerificationRepository.save(identityVerification());
        store(identityVerification, idCard, DocumentType.ID_CARD);
        store(identityVerification, passport, DocumentType.PASSPORT);
        return List.of(idCard.getUploadId(), passport.getUploadId());
    }

    private DocumentSubmitResult acceptedSubmit(final ObjectNode session, final DocumentType type) {
        return singleResult(submitAccepted(session, type));
    }

    private DocumentsSubmitResult submitAccepted(final ObjectNode session, final DocumentType type) {
        SERVER.reset();
        respondWithSession(session);
        final DocumentsSubmitResult submitResult = submit(document(UUID.randomUUID().toString(), type, SESSION_ID));
        assertThat(submitResult.getExtractedPhotoId()).isNotNull();
        return submitResult;
    }

    private void store(final DocumentSubmitResult submitted, final DocumentType type) {
        store(identityVerificationRepository.save(identityVerification()), submitted, type);
    }

    private void store(final IdentityVerificationEntity identityVerification, final DocumentSubmitResult submitted, final DocumentType type) {
        final DocumentVerificationEntity savedDocument = storeWithoutResult(identityVerification, submitted.getUploadId(), type);

        final DocumentResultEntity documentResult = new DocumentResultEntity();
        documentResult.setDocumentVerification(savedDocument);
        documentResult.setPhase(DocumentProcessingPhase.UPLOAD);
        documentResult.setVerificationResult(submitted.getValidationResult());
        documentResult.setExtractedData(submitted.getExtractedData());
        documentResult.setTimestampCreated(new Date());
        documentResultRepository.save(documentResult);
    }

    private DocumentVerificationEntity storeWithoutResult(final IdentityVerificationEntity identityVerification, final String uploadId, final DocumentType type) {
        final DocumentVerificationEntity document = new DocumentVerificationEntity();
        document.setActivationId("activation-1");
        document.setIdentityVerification(identityVerification);
        document.setType(type);
        document.setStatus(DocumentStatus.VERIFICATION_PENDING);
        document.setUploadId(uploadId);
        document.setProviderName("readid");
        document.setTimestampCreated(new Date());
        return documentVerificationRepository.save(document);
    }

    private List<String> storeIdCardAndPassportWithoutResult() {
        final DocumentSubmitResult idCard = acceptedSubmit(ReadIdTestSessions.ok(), DocumentType.ID_CARD);
        final IdentityVerificationEntity identityVerification = identityVerificationRepository.save(identityVerification());
        store(identityVerification, idCard, DocumentType.ID_CARD);
        final String passportUploadId = UUID.randomUUID().toString();
        storeWithoutResult(identityVerification, passportUploadId, DocumentType.PASSPORT);
        return List.of(idCard.getUploadId(), passportUploadId);
    }

    private static IdentityVerificationEntity identityVerification() {
        final IdentityVerificationEntity identityVerification = new IdentityVerificationEntity();
        identityVerification.setActivationId("activation-1");
        identityVerification.setUserId("user-1");
        identityVerification.setProcessId(PROCESS_ID);
        identityVerification.setStatus(IdentityVerificationStatus.IN_PROGRESS);
        identityVerification.setPhase(IdentityVerificationPhase.DOCUMENT_UPLOAD);
        identityVerification.setTimestampCreated(new Date());
        return identityVerification;
    }

    private static void respondWithSession(final ObjectNode... sessions) {
        SERVER.respond("POST", "/finish", json(200, "{}"));
        SERVER.respond("GET", "Sessions(", Stream.of(sessions).map(it -> json(200, it.toString())).toArray(MockResponse[]::new));
        SERVER.respond("GET", "/faceImage/", faceImage(FACE_IMAGE));
        SERVER.respond("DELETE", "Sessions(", status(204));
    }

    private static MockResponse faceImage(final byte[] image) {
        return status(200).setHeader("Content-Type", "image/jpeg").setBody(new Buffer().write(image));
    }

    private static byte[] jpeg(final int width, final int height) {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpeg", output);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return output.toByteArray();
    }

    private DocumentsSubmitResult submit(final SubmittedDocument document) {
        return submit(document, PROCESS_ID);
    }

    private DocumentsSubmitResult submit(final SubmittedDocument document, final String processId) {
        return submit(List.of(document), processId);
    }

    private DocumentsSubmitResult submit(final List<SubmittedDocument> documents, final String processId) {
        documents.forEach(it -> it.setProcessId(processId));
        return new TransactionTemplate(transactionManager).execute(status -> provider.submitDocuments(new OwnerId(), documents));
    }

    private static SubmittedDocument processDocument(final String providerSessionId) {
        final SubmittedDocument document = document(UUID.randomUUID().toString(), DocumentType.ID_CARD, providerSessionId);
        document.setProcessId(PROCESS_ID);
        return document;
    }

    private static SubmittedDocument document(final String documentId, final DocumentType type, final String providerSessionId) {
        final SubmittedDocument document = new SubmittedDocument();
        document.setDocumentId(documentId);
        document.setType(type);
        document.setProviderSessionId(providerSessionId);
        return document;
    }

    private static DocumentSubmitResult singleResult(final DocumentsSubmitResult submitResult) {
        assertThat(submitResult.getResults()).hasSize(1);
        return submitResult.getResults().get(0);
    }

    private static void assertRejected(final DocumentSubmitResult result, final String code) {
        assertThat(result.getRejectReason()).isEqualTo("Rejected by provider");
        assertThat(result.getErrorDetail()).isNull();
        assertThat(result.getExtractedData()).isEqualTo("{}");
        assertThat(evaluationCodes(result)).contains(code);
        assertThat(UUID.fromString(result.getUploadId())).isNotNull();
    }

    private static void assertFailed(final DocumentSubmitResult result, final String errorDetail) {
        assertThat(result.getErrorDetail()).isEqualTo(errorDetail);
        assertThat(result.getRejectReason()).isNull();
        assertThat(result.getValidationResult()).isNull();
    }

    private static List<String> evaluationCodes(final DocumentSubmitResult result) {
        return ReadIdTestSessions.MAPPER.readTree(result.getValidationResult()).path("evaluation").path("failedChecks")
                .valueStream().map(it -> it.path("code").asString()).toList();
    }

    private static RecordedRequest apiRequest(final String method, final String pathFragment) {
        return apiRequests(method, pathFragment).stream().findFirst().orElseThrow();
    }

    private static List<RecordedRequest> apiRequests(final String method, final String pathFragment) {
        return SERVER.apiRequests().stream()
                .filter(it -> method.equals(it.getMethod()) && String.valueOf(it.getPath()).contains(pathFragment))
                .toList();
    }

    private static List<RecordedRequest> deleteRequests() {
        return apiRequests("DELETE", "Sessions(");
    }

    private static MockReadIdServer startServer() {
        try {
            return new MockReadIdServer();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
