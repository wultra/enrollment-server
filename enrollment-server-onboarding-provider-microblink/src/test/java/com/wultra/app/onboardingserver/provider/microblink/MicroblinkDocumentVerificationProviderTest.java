/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2025 Wultra s.r.o.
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
package com.wultra.app.onboardingserver.provider.microblink;

import com.wultra.app.enrollmentserver.model.enumeration.CardSide;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentVerificationStatus;
import com.wultra.app.enrollmentserver.model.enumeration.ProcessedDocumentDataType;
import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.common.database.DocumentDataRepository;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.ProcessedDocumentDataRepository;
import com.wultra.app.onboardingserver.common.database.entity.DocumentDataEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.ProcessedDocumentDataEntity;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.app.onboardingserver.provider.microblink.api.DocumentVerificationResponse;
import com.wultra.app.onboardingserver.provider.microblink.model.api.*;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import org.bouncycastle.util.Arrays;
import org.json.JSONException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Test for {@link MicroblinkDocumentVerificationProvider}.
 *
 * @author Michal Rozehnal, michal.rozehnal@wultra.com
 */
@ExtendWith(MockitoExtension.class)
class MicroblinkDocumentVerificationProviderTest {

    private static final Pattern MICROBLINK_RESPONSE_IMAGE_PATTERN = Pattern.compile("""
                    "images"\\s*:\\s*\\[.*?]\\s*,?""",
            Pattern.DOTALL
    );

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private static final String USER_ID = "fc87e60a-85fe-405c-bfa3-9580211e1670";
    private static final String ACTIVATION_ID = "da15f970-d939-46f0-abe7-7858e74ea3b0";

    private static final List<MicroblinkConfigProperties.SdkConfig> MOBILE_SDK_CONFIGS = List.of(
            new MicroblinkConfigProperties.SdkConfig("app1", "ios", "source1-ios-1"),
            new MicroblinkConfigProperties.SdkConfig("app1", "android", "source1-android-1"),
            new MicroblinkConfigProperties.SdkConfig("app2", "ios", "source2-ios-1")
    );

    private static final String DOCUMENT_ID_CARD_FRONT_ID = "id-card-front";
    private static final String DOCUMENT_ID_CARD_FRONT_UPLOAD_ID = "52ca4d10-06ac-442c-934c-9d085ab18934";
    private static final byte[] DOCUMENT_ID_CARD_FRONT_IMAGE_DATA = Base64.getDecoder().decode("ZHVtbXlfZnJvbnRfZG9jdW1lbnQ=");

    private static final String DOCUMENT_ID_CARD_BACK_ID = "id-card-back";
    private static final String DOCUMENT_ID_CARD_BACK_UPLOAD_ID = "bdfb45ce-a808-4b65-86a8-9f5f184c56f6";

    private static final String DOCUMENT_DRIVING_LICENSE_FRONT_ID = "driving-license-front";
    private static final String DOCUMENT_DRIVING_LICENSE_FRONT_UPLOAD_ID = "c3e1f7b8-9d2e-4f6a-8b7c-5d4e3f2a1b0c";

    private static final String DOCUMENT_DRIVING_LICENSE_BACK_ID = "driving-license-back";
    private static final String DOCUMENT_DRIVING_LICENSE_BACK_UPLOAD_ID = "d4f2a1b0-c3e1-f7b8-9d2e-4f6a8b7c5d4e";

    private static final String FACE_PHOTO_ID = "c1a4f5e2-3b6d-4f8e-9a1b-2c3d4e5f6a7b";
    private static final byte[] FACE_PHOTO_DATA = Base64.getDecoder().decode("dGVzdF9mYWNlX2ltYWdlX2RhdGE=");
    private static final String EXTRACTED_DATA_JSON = "[{\"testField\":\"testValue\"}]";

    private static final long TIMESTAMP_ASSERT_DELTA_MS = 1_000;

    private OwnerId ownerId;

    private MicroblinkDocumentVerificationProvider.DocumentVerificationData verificationDocumentCardIdFront;
    private MicroblinkDocumentVerificationProvider.DocumentVerificationData verificationDocumentCardIdBack;
    private MicroblinkDocumentVerificationProvider.DocumentVerificationData verificationDocumentDrivingLicenseFront;
    private MicroblinkDocumentVerificationProvider.DocumentVerificationData verificationDocumentDrivingLicenseBack;

    private SubmittedDocument submittedDocumentIdCardFront;
    private SubmittedDocument submittedDocumentIdCardBack;

    private DocumentVerificationResponse.Extraction idCardExtraction;

    @Mock
    private RestClient restClient;

    @Mock
    private DocumentDataRepository documentDataRepository;

    @Mock
    private ProcessedDocumentDataRepository processedDocumentDataRepository;

    @Mock
    private DocumentVerificationRepository documentVerificationRepository;

    @Mock
    private MicroblinkConfigProperties microblinkConfigProperties;

    @Mock
    private MicroblinkExtractedDataParser microblinkExtractedDataParser;

    private MicroblinkDocumentVerificationProvider provider;

    @Captor
    private ArgumentCaptor<List<DocumentDataEntity>> documentDataEntitiesCaptor;

    @Captor
    private ArgumentCaptor<List<ProcessedDocumentDataEntity>> processedDocumentDataEntityCaptor;

    @BeforeEach
    void setUp() {
        ownerId = new OwnerId();
        ownerId.setUserId(USER_ID);
        ownerId.setActivationId(ACTIVATION_ID);

        verificationDocumentCardIdFront = buildVerificationDataDocument(
                DOCUMENT_ID_CARD_FRONT_ID,
                DOCUMENT_ID_CARD_FRONT_UPLOAD_ID,
                DocumentType.ID_CARD,
                CardSide.FRONT,
                "document_front.jpg",
                new byte[] {1}
        );

        verificationDocumentCardIdBack = buildVerificationDataDocument(
                DOCUMENT_ID_CARD_BACK_ID,
                DOCUMENT_ID_CARD_BACK_UPLOAD_ID,
                DocumentType.ID_CARD,
                CardSide.BACK,
                "document_back.jpg",
                new byte[] {2}
        );

        verificationDocumentDrivingLicenseFront = buildVerificationDataDocument(
                DOCUMENT_DRIVING_LICENSE_FRONT_ID,
                DOCUMENT_DRIVING_LICENSE_FRONT_UPLOAD_ID,
                DocumentType.DRIVING_LICENSE,
                CardSide.FRONT,
                "driving_license_front.jpg",
                new byte[] {3}
        );

        verificationDocumentDrivingLicenseBack = buildVerificationDataDocument(
                DOCUMENT_DRIVING_LICENSE_BACK_ID,
                DOCUMENT_DRIVING_LICENSE_BACK_UPLOAD_ID,
                DocumentType.DRIVING_LICENSE,
                CardSide.BACK,
                "driving_license_back.jpg",
                new byte[] {4}
        );

        submittedDocumentIdCardFront = buildSubmittedDocument(verificationDocumentCardIdFront);
        submittedDocumentIdCardBack = buildSubmittedDocument(verificationDocumentCardIdBack);

        idCardExtraction = new DocumentVerificationResponse.Extraction(
                List.of(),
                new DocumentVerificationResponse.ExtractionClassInfo("Id", null));

        final var objectMapper = JsonMapper.builder().build();

        when(microblinkConfigProperties.getMobileSdkConfigs()).thenReturn(MOBILE_SDK_CONFIGS);

        provider = new MicroblinkDocumentVerificationProvider(
                restClient,
                objectMapper,
                microblinkConfigProperties,
                documentDataRepository,
                processedDocumentDataRepository,
                documentVerificationRepository,
                microblinkExtractedDataParser
        );
    }

    @ParameterizedTest
    @CsvSource({
            ",",
            "app1,",
            ",ios",
            "app2,android"
    })
    void testInitVerificationSdk_sdkConfigNotFound_responseWithoutLicenseKey(final String origin, final String platform) {
        // given
        final var initParams = new HashMap<String, String>();
        initParams.put("origin", origin);
        initParams.put("platform", platform);

        // when
        final var result = provider.initVerificationSdk(ownerId, Collections.unmodifiableMap(initParams));

        // then
        assertEquals(new VerificationSdkInfo(), result);
    }

    @ParameterizedTest
    @CsvSource({
            "app1,ios,source1-ios-1",
            "app1,android,source1-android-1",
            "app2,ios,source2-ios-1"
    })
    void testInitVerificationSdk_sdkConfigFound_responseWithLicenseKey(final String origin, final String platform, final String expectedLicenseKey) {
        // given
        final var initParams = Map.of("origin", origin, "platform", platform);

        // when
        final var result = provider.initVerificationSdk(ownerId, initParams);

        // then
        assertEquals(new VerificationSdkInfo(Map.of("license-key", expectedLicenseKey)), result);
    }

    @Test
    void testSubmitDocuments_multipleDocumentsOfSameTypeAndSide_exceptionIsThrown() {
        // given
        submittedDocumentIdCardBack.setSide(CardSide.FRONT);

        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        // when
        final var exception = assertThrows(DocumentVerificationException.class, () -> provider.submitDocuments(ownerId, submittedDocuments));

        // then
        assertEquals("Multiple documents of type ID_CARD and side FRONT found. Document ids: [id-card-front, id-card-back]", exception.getMessage());
    }

    @Test
    void testSubmitDocuments_clientThrowsException_exceptionIsThrown() throws RestClientException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenThrow(new RestClientException("Test exception", HttpStatus.SERVICE_UNAVAILABLE, "Test error body", null));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var exception = assertThrows(RemoteCommunicationException.class, () -> provider.submitDocuments(ownerId, submittedDocuments));

        // then
        assertEquals("Failed REST API call to Microblink, statusCode=503 SERVICE_UNAVAILABLE, responseBody='Test error body'", exception.getMessage());
        assertNotNull(exception.getCause());
    }

    @Test
    void testSubmitDocuments_clientResponseWithoutBody_exceptionIsThrown() throws RestClientException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok().build());

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var exception = assertThrows(DocumentVerificationException.class, () -> provider.submitDocuments(ownerId, submittedDocuments));

        // then
        assertEquals("Response body is empty", exception.getMessage());
    }

    @Test
    void testSubmitDocuments_exceptionWhenParsingResponseBody_exceptionIsThrown() throws RestClientException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok("{ invalidJson, \"traceId\": \"123\" }"));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var exception = assertThrows(DocumentVerificationException.class, () -> provider.submitDocuments(ownerId, submittedDocuments));

        // then
        assertEquals("Failed to parse Microblink API response", exception.getMessage());
    }

    @Test
    void testSubmitDocuments_documentForFacePhotoNotProvided_responseWithoutFacePhotoId() throws RestClientException, DocumentVerificationException, RemoteCommunicationException {
        // given
        submittedDocumentIdCardFront.setType(DocumentType.UNKNOWN);
        submittedDocumentIdCardBack.setType(DocumentType.UNKNOWN);
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", "[]", "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var response = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertNull(response.getExtractedPhotoId());
    }

    @Test
    void testSubmitDocuments_microblinkResponseWithoutPhoto_responseWithoutFacePhotoId() throws RestClientException, DocumentVerificationException, RemoteCommunicationException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", "[]", "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var response = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertNull(response.getExtractedPhotoId());
    }

    @Test
    void testSubmitDocuments_facePhotoExtracted_responseWithFacePhotoId() throws RestClientException, DocumentVerificationException, RemoteCommunicationException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", buildFaceImageJson(), "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var response = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertDoesNotThrow(() -> UUID.fromString(response.getExtractedPhotoId()));
    }

    @Test
    void testSubmitDocuments_facePhotoExtracted_photoIsSaved() throws RestClientException, DocumentVerificationException, RemoteCommunicationException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", buildFaceImageJson(), "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        provider.submitDocuments(ownerId, submittedDocuments);

        // then
        verify(processedDocumentDataRepository).saveAll(processedDocumentDataEntityCaptor.capture());

        final var storedProcessedData = processedDocumentDataEntityCaptor.getValue();
        assertEquals(1, storedProcessedData.size());
        assertStoredFaceImage(storedProcessedData.get(0));
    }

    @Test
    void testSubmitDocuments_microblinkRejectResponse_correctResponse() throws RestClientException, DocumentVerificationException, RemoteCommunicationException, JacksonException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.REJECT,
                Type.ID,
                "[]",
                buildFaceImageJson(),
                buildMessage(),
                null
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertResultForRejectResponse(result, responseJson);
    }

    @Test
    void testSubmitDocuments_microblinkRejectResponseWithoutMessages_fallbackRejectReason() throws Exception {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.REJECT,
                Type.ID,
                "[]",
                buildFaceImageJson(),
                "[]",
                null
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertEquals("Rejected documents: [id-card-front, id-card-back]", result.getRejectReason());
        assertEquals(2, result.getResults().size());
        result.getResults().forEach(documentResult ->
                assertEquals("Rejected by provider", documentResult.getRejectReason()));
    }

    @ParameterizedTest
    @CsvSource({
            "ACCEPT,FAIL,false",
            "RETRY,PASS,true",
            ",PASS,true"
    })
    void testSubmitDocuments_decisionByRecommendedOutcome(final RecommendedOutcome recommendedOutcome, final CheckResult checkResult, final boolean expectedRejected) throws Exception {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = buildMicroblinkResponseJson(recommendedOutcome, checkResult, Type.ID, "[]", buildFaceImageJson(), "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertEquals(2, result.getResults().size());
        result.getResults().forEach(documentResult ->
                assertEquals(expectedRejected, documentResult.getRejectReason() != null));
    }

    @ParameterizedTest
    @MethodSource("requiredChecksScenarios")
    void testSubmitDocuments_decisionByRequiredChecks(
            final List<String> requiredChecks,
            final Map<String, String> secondLevelCheckResults,
            final boolean expectedRejected) throws Exception {

        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", buildFaceImageJson(), "[]", null, buildChecksJson(secondLevelCheckResults)
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());
        when(microblinkConfigProperties.getRequiredChecks()).thenReturn(requiredChecks);

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertEquals(2, result.getResults().size());
        result.getResults().forEach(documentResult ->
                assertEquals(expectedRejected, documentResult.getRejectReason() != null));
    }

    @Test
    void testSubmitDocuments_requiredChecks_passingSecondLevelChecksAcrossTwoGroups_notRejected() throws Exception {
        // given, required checks spread across two different 1st level groups, both passing
        final var checksJson = buildChecksJson(List.of(
                Map.of("DataIntegrityCheck", "Pass"),
                Map.of("GenerativeAiCheck", "Pass")
        ));

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck", "GenerativeAiCheck"), checksJson);

        // then
        assertNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_passingGroupNotCountedAsSecondLevelCheck_rejected() throws Exception {
        // given, the 1st level group itself is named and passing like a required check, but it has no 2nd
        // level check of that name - a required check missing from the 2nd level must still fail
        final var checksJson = """
                [{"name": "DataIntegrityCheck", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "OtherCheck", "result": "Pass", "type": "Check"}]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_passingThirdLevelCheckNotCountedAsSecondLevelCheck_rejected() throws Exception {
        // given, a 3rd level sub-check is named and passing like a required check, but the required check
        // itself is not present at the 2nd level - deeper levels must not be inspected
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "MatchCheck", "result": "Fail", "type": "TieredCheck",
                              "checks": [{"name": "DataIntegrityCheck", "result": "Pass", "type": "FieldCheck"}]}]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_requiredCheckWithOmittedResult_rejectedWithoutThrowing() throws Exception {
        // given, the required check is present at the 2nd level but has no "result" field at all
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "type": "Check"}]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_requiredCheckWithNullResult_rejectedWithoutThrowing() throws Exception {
        // given, the required check is present at the 2nd level but has an explicit JSON null "result"
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "result": null, "type": "Check"}]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_unrelatedCheckWithOmittedResult_doesNotPreventAcceptance() throws Exception {
        // given, an unrelated (not required) 2nd level check has no "result" field, the required check passes
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [
                      {"name": "DataIntegrityCheck", "result": "Pass", "type": "Check"},
                      {"name": "GenerativeAiCheck", "type": "Check"}
                  ]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_duplicateCheckNameFailThenPassAcrossGroups_rejected() throws Exception {
        // given, the same required check name occurs in two groups: the first occurrence fails, the second
        // (later in document order) passes - the earlier failure must not be overwritten by the later pass
        final var checksJson = buildChecksJson(List.of(
                Map.of("DataIntegrityCheck", "Fail"),
                Map.of("DataIntegrityCheck", "Pass")
        ));

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    @Test
    void testSubmitDocuments_requiredChecks_duplicateCheckNamePassThenFailAcrossGroups_rejected() throws Exception {
        // given, the same required check name occurs in two groups: the first occurrence passes, the second
        // (later in document order) fails - the result must still be treated as not passing
        final var checksJson = buildChecksJson(List.of(
                Map.of("DataIntegrityCheck", "Pass"),
                Map.of("DataIntegrityCheck", "Fail")
        ));

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertNotNull(rejectReason);
    }

    private String submitWithChecks(final List<String> requiredChecks, final String checksJson) throws Exception {
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", buildFaceImageJson(), "[]", null, checksJson
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());
        when(microblinkConfigProperties.getRequiredChecks()).thenReturn(requiredChecks);

        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        assertEquals(2, result.getResults().size());
        final var rejectReasons = result.getResults().stream().map(DocumentSubmitResult::getRejectReason).distinct().toList();
        assertEquals(1, rejectReasons.size(), "all documents in the response are expected to share the same reject reason");
        return rejectReasons.get(0);
    }

    @Test
    void testSubmitDocuments_requiredCheckFailed_rejectedByInternalConfiguration() throws Exception {
        // given
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "result": "Fail", "type": "Check"}]}]
                """;

        // when
        final var rejectReason = submitWithChecks(List.of("DataIntegrityCheck"), checksJson);

        // then
        assertEquals("Rejected by internal configuration", rejectReason);
    }

    @Test
    void testSubmitDocuments_extractedTypeDoesNotMatchClaimedType_rejectedAtSubmit() throws Exception {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.DL, "[]", buildFaceImageJson(), "[]", null);

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());
        when(microblinkConfigProperties.isExtractedDataCheckEnabled()).thenReturn(true);

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertEquals(2, result.getResults().size());
        result.getResults().forEach(documentResult ->
                assertEquals("Extracted document type Dl does not match claimed type ID_CARD", documentResult.getRejectReason()));
    }

    @Test
    void testEvaluateDetails_failedChecksAndRequiredChecks_providerAndInternalDetails() {
        // given
        final var checksJson = """
                [{"name": "Group", "result": "Fail", "type": "DetailedCheck",
                  "checks": [
                      {"name": "MatchCheck", "result": "Fail", "type": "TieredCheck",
                       "checks": [{"field": "FirstName", "result": "Fail", "type": "FieldCheck"}]},
                      {"name": "DataIntegrityCheck", "result": "Fail", "type": "Check"},
                      {"name": "GenerativeAiCheck", "result": "Pass", "type": "Check"},
                      {"name": "MRZCheck", "result": "NotPerformed", "type": "Check"}
                  ]}]
                """;
        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", "[]", "[]", null, checksJson);
        when(microblinkConfigProperties.getRequiredChecks()).thenReturn(List.of("DataIntegrityCheck", "MRZCheck"));

        // when
        final var details = provider.evaluateDetails(responseJson);

        // then
        assertEquals(
                List.of(
                        DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.PROVIDER, "MatchCheck"),
                        DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.PROVIDER, "DataIntegrityCheck"),
                        DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.INTERNAL, "DataIntegrityCheck"),
                        DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.INTERNAL, "MRZCheck")
                ),
                details
        );
    }

    @Test
    void testEvaluateDetails_noFailedChecks_empty() {
        // given
        final var checksJson = """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "result": "Pass", "type": "Check"}]}]
                """;
        final var responseJson = buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", "[]", "[]", null, checksJson);

        // when
        final var details = provider.evaluateDetails(responseJson);

        // then
        assertTrue(details.isEmpty());
    }

    @Test
    void testEvaluateDetails_invalidOrMissingResult_empty() {
        assertTrue(provider.evaluateDetails(null).isEmpty());
        assertTrue(provider.evaluateDetails("not a json").isEmpty());
    }

    @Test
    void testSubmitDocuments_notAcceptedResponseWithoutMessages_fallbackRejectReason() throws Exception {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);
        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );
        final var responseJson = """
                {
                    "verification": {
                        "recommendedOutcome": "Retry",
                        "result": "Pass"
                    },
                    "extraction": {
                        "overall": [],
                        "classInfo": {
                            "type": "Id"
                        }
                    },
                    "images": []
                }
                """;

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));
        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);
        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertEquals(2, result.getResults().size());
        result.getResults().forEach(documentResult ->
                assertEquals("Rejected by provider", documentResult.getRejectReason()));
    }

    @Test
    void testSubmitDocuments_microblinkPassResponse_correctResponse() throws RestClientException, DocumentVerificationException, RemoteCommunicationException, JacksonException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.ACCEPT,
                Type.ID,
                "[]",
                buildFaceImageJson(),
                "[]",
                null
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkExtractedDataParser.parseExtractedData("[]", idCardExtraction)).thenReturn(EXTRACTED_DATA_JSON);

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        assertResultForPassResponse(result, responseJson);
    }

    @Test
    void testSubmitDocuments_successfulUpload_documentDataAreSaved() throws RestClientException, DocumentVerificationException, RemoteCommunicationException {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront, submittedDocumentIdCardBack);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                verificationDocumentCardIdBack.image().getData()
        );

        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.ACCEPT,
                Type.ID,
                "[]",
                buildFaceImageJson(),
                "[]",
                null
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        // when
        final var result = provider.submitDocuments(ownerId, submittedDocuments);

        // then
        verify(documentDataRepository).saveAll(documentDataEntitiesCaptor.capture());
        assertSavedDocumentsData(documentDataEntitiesCaptor.getValue(), result);
    }

    @Test
    void testSubmitDocuments_documentVerificationEntityWithoutSide_firstDocumentVerificationIdForDocumentTypeIsSet() throws Exception {
        // given
        final var submittedDocuments = List.of(submittedDocumentIdCardFront);

        final var apiRequest = buildMicroblinkRequest(
                verificationDocumentCardIdFront.image().getData(),
                null
        );

        final var responseJson = buildMicroblinkResponseJson(
                RecommendedOutcome.ACCEPT,
                Type.ID,
                "[]",
                buildImagesJson(),
                "[]",
                null
        );

        when(restClient.post("/api/v2/docver", apiRequest, new ParameterizedTypeReference<String>() {}))
                .thenReturn(ResponseEntity.ok(responseJson));

        when(microblinkConfigProperties.getRequestOptions()).thenReturn(buildRequestOptions());

        final var verificationDocumentCardIdBackWithoutSide = verificationDocumentCardIdBack.toBuilder()
                .side(null)
                .build();

        final var documentVerifications = buildDocumentVerifications(
                List.of(verificationDocumentCardIdFront, verificationDocumentCardIdBackWithoutSide),
                Set.of());

        when(documentVerificationRepository.findAllByActivationIdByTypes(ACTIVATION_ID, Set.of(DocumentType.ID_CARD)))
                .thenReturn(documentVerifications);

        // when
        provider.submitDocuments(ownerId, submittedDocuments);

        // then
        verify(processedDocumentDataRepository).saveAll(processedDocumentDataEntityCaptor.capture());
        assertSavedProcessedDocumentData(processedDocumentDataEntityCaptor.getValue());
    }


    @Test
    void testVerifyDocuments_emptyDocumentVerifications_failResult() {
        // given
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(List.of());

        // when
        final var result = provider.verifyDocuments(ownerId, List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID));

        // then
        assertEquals(DocumentVerificationStatus.FAILED, result.getStatus());
        assertEquals("Microblink provider exception: DocumentVerificationException No document verification data found for uploadIds: [52ca4d10-06ac-442c-934c-9d085ab18934]", result.getErrorDetail());
    }

    @Test
    void testVerifyDocuments_missingDocumentVerification_failResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID, DOCUMENT_ID_CARD_BACK_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, buildVerificationResultJson("John"), "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.FAILED, result.getStatus());
        assertEquals("Microblink provider exception: DocumentVerificationException Document verification data not found for uploadId=bdfb45ce-a808-4b65-86a8-9f5f184c56f6", result.getErrorDetail());
    }

    @Test
    void testVerifyDocuments_microblinkResponseParseError_failResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "invalid_json", "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.FAILED, result.getStatus());
        assertEquals("Microblink provider exception: DocumentVerificationException Failed to parse provider response for uploadId=52ca4d10-06ac-442c-934c-9d085ab18934", result.getErrorDetail());
    }

    @Test
    void testVerifyDocuments_missingDocumentResult_failResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of());
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.FAILED, result.getStatus());
        assertEquals("Microblink provider exception: DocumentVerificationException Document result not found for uploadId=52ca4d10-06ac-442c-934c-9d085ab18934", result.getErrorDetail());
    }

    @Test
    void testVerifyDocuments_microblinkReject_reject() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.REJECT, Type.ID, buildVerificationResultJson("John"), "[]", buildMessage(), null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, result.getStatus());
        assertEquals("Some documents in the set were rejected by the provider", result.getRejectReason());
    }

    @Test
    void testVerifyDocuments_microblinkRejectWithoutMessages_fallbackRejectReason() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.REJECT, Type.ID, buildVerificationResultJson("John"), "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, result.getStatus());
        assertEquals("Some documents in the set were rejected by the provider", result.getRejectReason());
    }

    @Test
    void testVerifyDocuments_extractedDocumentTypeIsNull_rejectResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, null, buildVerificationResultJson("John"), "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        when(microblinkConfigProperties.isExtractedDataCheckEnabled()).thenReturn(true);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, result.getStatus());
        assertEquals("Extracted document type null does not match claimed type ID_CARD", result.getRejectReason());
    }

    @Test
    void testVerifyDocuments_extractedDocumentTypeIsUnknown_rejectResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.HEALTH_INSURANCE_CARD, buildVerificationResultJson("John"), "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        when(microblinkConfigProperties.isExtractedDataCheckEnabled()).thenReturn(true);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, result.getStatus());
        assertEquals("Extracted document type HealthInsuranceCard does not match claimed type ID_CARD", result.getRejectReason());
    }

    @Test
    void testVerifyDocuments_extractedDataIsNullAndVerificationEnabled_rejectResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        when(microblinkConfigProperties.isExtractedDataCheckEnabled()).thenReturn(true);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, result.getStatus());
        assertEquals("Document data crosscheck failed for fields: [firstName, lastName, dateOfBirth]", result.getRejectReason());
    }

    @Test
    void testVerifyDocuments_extractedDataIsNullAndVerificationDisabled_acceptResult() {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", "[]", "[]", null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(DocumentVerificationStatus.ACCEPTED, result.getStatus());
    }

    @ParameterizedTest
    @CsvSource({
            "ACCEPT,FAIL,ACCEPTED",
            "ACCEPT,PASS,ACCEPTED",
            "ACCEPT,NOT_PERFORMED,ACCEPTED",
            "RETRY,PASS,REJECTED",
            "REJECT,PASS,REJECTED",
            "MANUALLY_REVIEW,PASS,REJECTED",
            "UNKNOWN,PASS,REJECTED",
            "UNDETERMINABLE,PASS,REJECTED",
            ",PASS,REJECTED"
    })
    void testVerifyDocuments_decisionByRecommendedOutcome(final RecommendedOutcome recommendedOutcome, final CheckResult checkResult, final DocumentVerificationStatus expectedStatus) {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(recommendedOutcome, checkResult, Type.ID, "[]", "[]", buildMessage(), null)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(expectedStatus, result.getStatus());
    }

    @ParameterizedTest
    @MethodSource("requiredChecksScenarios")
    void testVerifyDocuments_decisionByRequiredChecks(
            final List<String> requiredChecks,
            final Map<String, String> secondLevelCheckResults,
            final boolean expectedRejected) {

        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(
                        RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", "[]", buildMessage(), null, buildChecksJson(secondLevelCheckResults)
                )
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);
        when(microblinkConfigProperties.getRequiredChecks()).thenReturn(requiredChecks);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(expectedRejected ? DocumentVerificationStatus.REJECTED : DocumentVerificationStatus.ACCEPTED, result.getStatus());
    }

    @Test
    void testVerifyDocuments_requiredCheckWithOmittedResult_rejectedWithoutThrowing() {
        // given, the required check is present at the 2nd level but has no "result" field at all
        final var status = verifyWithChecks(List.of("DataIntegrityCheck"), """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "type": "Check"}]}]
                """);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, status);
    }

    @Test
    void testVerifyDocuments_requiredCheckWithNullResult_rejectedWithoutThrowing() {
        // given, the required check is present at the 2nd level but has an explicit JSON null "result"
        final var status = verifyWithChecks(List.of("DataIntegrityCheck"), """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [{"name": "DataIntegrityCheck", "result": null, "type": "Check"}]}]
                """);

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, status);
    }

    @Test
    void testVerifyDocuments_unrelatedCheckWithNullResult_doesNotPreventAcceptance() {
        // given, an unrelated (not required) 2nd level check has an explicit JSON null "result", the required check passes
        final var status = verifyWithChecks(List.of("DataIntegrityCheck"), """
                [{"name": "Group", "result": "Pass", "type": "DetailedCheck",
                  "checks": [
                      {"name": "DataIntegrityCheck", "result": "Pass", "type": "Check"},
                      {"name": "GenerativeAiCheck", "result": null, "type": "Check"}
                  ]}]
                """);

        // then
        assertEquals(DocumentVerificationStatus.ACCEPTED, status);
    }

    @Test
    void testVerifyDocuments_duplicateCheckNameFailThenPassAcrossGroups_rejected() {
        // given, the same required check name occurs in two groups: the first occurrence fails, the second
        // (later in document order) passes - the earlier failure must not be overwritten by the later pass
        final var status = verifyWithChecks(List.of("DataIntegrityCheck"), buildChecksJson(List.of(
                Map.of("DataIntegrityCheck", "Fail"),
                Map.of("DataIntegrityCheck", "Pass")
        )));

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, status);
    }

    @Test
    void testVerifyDocuments_duplicateCheckNamePassThenFailAcrossGroups_rejected() {
        // given, the same required check name occurs in two groups: the first occurrence passes, the second
        // (later in document order) fails - the result must still be treated as not passing
        final var status = verifyWithChecks(List.of("DataIntegrityCheck"), buildChecksJson(List.of(
                Map.of("DataIntegrityCheck", "Pass"),
                Map.of("DataIntegrityCheck", "Fail")
        )));

        // then
        assertEquals(DocumentVerificationStatus.REJECTED, status);
    }

    private DocumentVerificationStatus verifyWithChecks(final List<String> requiredChecks, final String checksJson) {
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(
                        RecommendedOutcome.ACCEPT, CheckResult.PASS, Type.ID, "[]", "[]", buildMessage(), null, checksJson
                )
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);
        when(microblinkConfigProperties.getRequiredChecks()).thenReturn(requiredChecks);

        final var result = provider.verifyDocuments(ownerId, uploadIds);
        return result.getStatus();
    }

    static Stream<Arguments> requiredChecksScenarios() {
        return Stream.of(
                // no requiredChecks configured -> only recommendedOutcome matters
                Arguments.of(List.of(), Map.of(), false),
                Arguments.of(null, Map.of("DataIntegrityCheck", "Fail"), false),
                // one required check configured
                Arguments.of(List.of("DataIntegrityCheck"), Map.of("DataIntegrityCheck", "Pass"), false),
                Arguments.of(List.of("DataIntegrityCheck"), Map.of("DataIntegrityCheck", "Fail"), true),
                Arguments.of(List.of("DataIntegrityCheck"), Map.of("DataIntegrityCheck", "Unknown"), true),
                Arguments.of(List.of("DataIntegrityCheck"), Map.of("DataIntegrityCheck", "NotPerformed"), true),
                Arguments.of(List.of("DataIntegrityCheck"), Map.of(), true),
                // not-required check failing does not affect the decision
                Arguments.of(List.of("DataIntegrityCheck"), Map.of("DataIntegrityCheck", "Pass", "GenerativeAiCheck", "Fail"), false),
                // multiple required checks configured
                Arguments.of(
                        List.of("DataIntegrityCheck", "GenerativeAiCheck"),
                        Map.of("DataIntegrityCheck", "Pass", "GenerativeAiCheck", "Pass"),
                        false
                ),
                Arguments.of(
                        List.of("DataIntegrityCheck", "GenerativeAiCheck"),
                        Map.of("DataIntegrityCheck", "Pass", "GenerativeAiCheck", "Fail"),
                        true
                ),
                Arguments.of(
                        List.of("DataIntegrityCheck", "GenerativeAiCheck"),
                        Map.of("DataIntegrityCheck", "Pass"),
                        true
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            ",0",
            "\"Low\",1",
            "\"Medium\",5",
            "\"High\",10",
            "\"Unknown\",0"
    })
    void testVerifyDocuments_score(final String certaintyLevel, Integer expectedScore) {
        // given
        final var uploadIds = List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID);

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, "[]", "[]", "[]", certaintyLevel)
        );

        final var documentVerifications = buildDocumentVerifications(List.of(verificationDocumentCardIdFront), Set.of(documentResult));
        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(documentVerifications);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        final var resultDocument = result.getResults().get(0);
        assertEquals(expectedScore, resultDocument.getVerificationScore());
    }

    @ParameterizedTest
    @CsvSource({
            ", true, REJECTED",
            "Bob, true, REJECTED",
            "John, true, ACCEPTED",
            ", false, ACCEPTED",
            "Bob, false, ACCEPTED",
            "John, false, ACCEPTED",
    })
    void testVerifyDocuments_multipleDocumentsCrosscheck(final String idCardFirstName, final boolean crosscheckEnabled, final DocumentVerificationStatus expectedResult) {
        // given
        final var uploadIds = List.of(
                DOCUMENT_ID_CARD_FRONT_UPLOAD_ID,
                DOCUMENT_ID_CARD_BACK_UPLOAD_ID,
                DOCUMENT_DRIVING_LICENSE_FRONT_UPLOAD_ID,
                DOCUMENT_DRIVING_LICENSE_BACK_UPLOAD_ID
        );

        final var idCardDocumentResult = new DocumentResultEntity();
        idCardDocumentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.ID, buildVerificationResultJson(idCardFirstName), "[]", "[]", null)
        );
        idCardDocumentResult.setExtractedData(buildExtractedDataJson(idCardFirstName));

        final var idCardVerifications = buildDocumentVerifications(
                List.of(verificationDocumentCardIdFront, verificationDocumentCardIdBack),
                Set.of(idCardDocumentResult)
        );
        final var drivingLicenseDocumentResult = new DocumentResultEntity();
        drivingLicenseDocumentResult.setVerificationResult(
                buildMicroblinkResponseJson(RecommendedOutcome.ACCEPT, Type.DL, buildVerificationResultJson("John"), "[]", "[]", null)
        );
        drivingLicenseDocumentResult.setExtractedData(buildExtractedDataJson("John"));

        final var drivingLicenseVerifications = buildDocumentVerifications(
                List.of(verificationDocumentDrivingLicenseFront, verificationDocumentDrivingLicenseBack),
                Set.of(drivingLicenseDocumentResult)
        );

        final var verifications = Stream.concat(idCardVerifications.stream(), drivingLicenseVerifications.stream())
                .toList();

        when(documentVerificationRepository.findAllByUploadIds(anyList())).thenReturn(verifications);
        when(microblinkConfigProperties.isExtractedDataCheckEnabled()).thenReturn(crosscheckEnabled);

        // when
        final var result = provider.verifyDocuments(ownerId, uploadIds);

        // then
        assertEquals(expectedResult, result.getStatus());
    }

    @Test
    void testCleanupDocuments_verificationDataDoesNotExists_exceptionIsNotThrown() {
        // given
        // -

        // when / then
        assertDoesNotThrow(() -> provider.cleanupDocuments(ownerId, List.of(DOCUMENT_ID_CARD_FRONT_UPLOAD_ID)));
    }

    @Test
    void testGetPhoto_photoDoesNotExist_exceptionIsThrown() {
        // given
        // -

        // when
        final var exception = assertThrows(DocumentVerificationException.class, () -> provider.getPhoto(FACE_PHOTO_ID));

        // then
        assertEquals("Photo with id c1a4f5e2-3b6d-4f8e-9a1b-2c3d4e5f6a7b not found", exception.getMessage());
    }

    @Test
    void testGetPhoto_photoExists_correctResponseIsReturned() throws DocumentVerificationException {
        // given
        final var facePhotoData = buildFacePhotoData();

        when(processedDocumentDataRepository.findById(FACE_PHOTO_ID)).thenReturn(Optional.of(facePhotoData));

        // when
        final var response = provider.getPhoto(FACE_PHOTO_ID);

        // then
        final var expectedResponse = Image.builder()
                .filename("FaceImage.jpg")
                .data(FACE_PHOTO_DATA)
                .build();

        assertEquals(expectedResponse, response);
    }

    @Test
    void testParseRejectionReasons_correctResponseIsReturned() {
        // given
        final var verificationResult = """
                    "verification": {
                        "certaintyLevel": "High",
                        "recommendedOutcome": "Reject",
                        "type": "DetailedCheck",
                        "result": "Fail",
                        "performedChecks": 10
                    }
                """;

        final var documentResult = new DocumentResultEntity();
        documentResult.setVerificationResult(verificationResult);

        // when
        final var result = provider.parseRejectionReasons(documentResult);

        // then
        assertArrayEquals(List.of(verificationResult).toArray(), result.toArray());
    }

    private DocumentVerificationRequest buildMicroblinkRequest(final byte[] documentFrontImageData, final byte[] documentBackImageData) {
        final var frontImageSource = new DocumentVerificationImageSource();
        frontImageSource.setBase64(
                Base64.getEncoder().encodeToString(documentFrontImageData)
        );

        final var backImageSource = Optional.ofNullable(documentBackImageData)
                .map(it -> {
                    final var image = new DocumentVerificationImageSource();
                    image.setBase64(Base64.getEncoder().encodeToString(it));
                    return image;
                })
                .orElse(null);

        final var options = new DocumentVerificationProcessingOptions();
        options.setReturnImageFormat(ImageFormat.JPG);
        options.setReturnFaceImage(true);
        options.setReturnFullDocumentImage(true);

        final var request = new DocumentVerificationRequest();
        request.setImageFront(frontImageSource);
        request.setImageBack(backImageSource);
        request.setOptions(options);
        request.setUseCase(null);
        return request;
    }

    private static String buildMessage() {
        return """
                [{
                  "code": "E004",
                  "message": "Test microblink message",
                  "status": "Error"
                }]
                """;
    }

    private static String buildMicroblinkResponseJson(
            final RecommendedOutcome recommendedOutcome,
            final Type extractedType,
            final String overallExtractionJson,
            final String imagesJson,
            final String messages,
            final String certaintyLevel
    ) {
        return buildMicroblinkResponseJson(recommendedOutcome, CheckResult.NOT_PERFORMED, extractedType, overallExtractionJson, imagesJson, messages, certaintyLevel);
    }

    private static String buildMicroblinkResponseJson(
            final RecommendedOutcome recommendedOutcome,
            final CheckResult checkResult,
            final Type extractedType,
            final String overallExtractionJson,
            final String imagesJson,
            final String messages,
            final String certaintyLevel
    ) {
        return buildMicroblinkResponseJson(recommendedOutcome, checkResult, extractedType, overallExtractionJson, imagesJson, messages, certaintyLevel, "[]");
    }

    private static String buildMicroblinkResponseJson(
            final RecommendedOutcome recommendedOutcome,
            final CheckResult checkResult,
            final Type extractedType,
            final String overallExtractionJson,
            final String imagesJson,
            final String messages,
            final String certaintyLevel,
            final String checksJson) {

        final var recommendedOutcomeJson = JSON_MAPPER.writeValueAsString(recommendedOutcome);
        final var checkResultJson = JSON_MAPPER.writeValueAsString(checkResult);
        return """
                {
                    "verification": {
                        "recommendedOutcome": %s,
                        "result": %s,
                        "certaintyLevel": %s
                    },
                    "extraction": {
                        "overall": %s,
                        "viz": {
                            "front": [
                                {
                                    "front": "dummy"
                                }
                            ],
                            "back": []
                        },
                        "classInfo": {
                            "type": "%s"
                        }
                    },
                    "runtime": {
                        "traceId": "00-0ffe7a27e6129c701d980635456f220f-001de07a3723b393-01"
                    },
                    "images": %s,
                    "messages": %s,
                    "checks": %s
                }
                """.formatted(recommendedOutcomeJson, checkResultJson, certaintyLevel, overallExtractionJson, extractedType, imagesJson, messages, checksJson);
    }

    /**
     * Builds a {@code checks} tree with a single 1st level group containing the given 2nd level checks,
     * each as {@code {"name": "<name>", "result": "<result>", "type": "Check"}}.
     */
    private static String buildChecksJson(final Map<String, String> resultByCheckName) {
        return buildChecksJson(List.of(resultByCheckName));
    }

    /**
     * Builds a {@code checks} tree with one 1st level group per given map, each group containing the given
     * 2nd level checks, each as {@code {"name": "<name>", "result": "<result>", "type": "Check"}}.
     */
    private static String buildChecksJson(final List<Map<String, String>> resultByCheckNamePerGroup) {
        final var groups = new ArrayList<String>();
        for (int groupIndex = 0; groupIndex < resultByCheckNamePerGroup.size(); groupIndex++) {
            groups.add(buildGroupJson(groupIndex, resultByCheckNamePerGroup.get(groupIndex)));
        }

        return "[%s]".formatted(String.join(",", groups));
    }

    private static String buildGroupJson(final int groupIndex, final Map<String, String> resultByCheckName) {
        final var secondLevelChecks = resultByCheckName.entrySet().stream()
                .map(MicroblinkDocumentVerificationProviderTest::buildCheckJson)
                .collect(Collectors.joining(","));
        return """
                {"name": "Group%d", "result": "Pass", "type": "DetailedCheck", "checks": [%s]}
                """.formatted(groupIndex, secondLevelChecks);
    }

    private static String buildCheckJson(final Map.Entry<String, String> entry) {
        return """
                {"name": "%s", "result": "%s", "type": "Check"}
                """.formatted(entry.getKey(), entry.getValue());
    }

    private static String buildVerificationResultJson(final String firstName) {
        return """
                [
                    {
                        "field": "FirstName",
                        "value": "%s"
                    },
                    {
                        "field": "LastName",
                        "value": "Doe"
                    },
                    {
                        "field": "DateOfBirth",
                        "day": 1,
                        "month": 2,
                        "year": 1990
                    }
                ]
                """.formatted(firstName);
    }

    private static String buildExtractedDataJson(final String firstName) {
        final var firstNameJsonValue = Optional.ofNullable(firstName)
                .map(it -> "\"" + it + "\"")
                .orElse(null);

        return """
                {
                    "givenNames": %s,
                    "surname": "Doe",
                    "dateOfBirth": "1990-02-01"
                }""".formatted(firstNameJsonValue);
    }

    private static String buildFaceImageJson() {
        return """
                [
                    {
                        "name": "FaceImage",
                        "base64": "dGVzdF9mYWNlX2ltYWdlX2RhdGE="
                    }
                ]
                """;
    }

    private static String buildImagesJson() {
        return """
                [
                    {
                        "name": "FaceImage",
                        "base64": "dGVzdF9mYWNlX2ltYWdlX2RhdGE="
                    },
                    {
                        "name": "FullDocumentFrontImage",
                        "base64": "ZHVtbXlfZnJvbnRfZG9jdW1lbnQ="
                    }
                ]
                """;
    }

    private void assertSavedDocumentsData(final List<DocumentDataEntity> storedEntities, final DocumentsSubmitResult submitResult) {
        final var documentResults = submitResult.getResults();

        assertEquals(documentResults.size(), storedEntities.size());

        final var documentIdToDocumentData = documentResults.stream()
                .collect(Collectors.toMap(
                        DocumentSubmitResult::getDocumentId,
                        i -> storedEntities.stream()
                                .filter(e -> Objects.equals(e.getId(), i.getUploadId()))
                                .findFirst()
                                .orElseThrow()
                ));

        final var idCardFrontDocumentData = documentIdToDocumentData.get(DOCUMENT_ID_CARD_FRONT_ID);
        assertDoesNotThrow(() -> UUID.fromString(idCardFrontDocumentData.getId()));
        assertArrayEquals(verificationDocumentCardIdFront.image().getData(), idCardFrontDocumentData.getData());
        assertEquals(new Date().getTime(), idCardFrontDocumentData.getTimestampCreated().getTime(), TIMESTAMP_ASSERT_DELTA_MS);

        final var idCardBackDocumentData = documentIdToDocumentData.get(DOCUMENT_ID_CARD_BACK_ID);
        assertDoesNotThrow(() -> UUID.fromString(idCardBackDocumentData.getId()));
        assertArrayEquals(verificationDocumentCardIdBack.image().getData(), idCardBackDocumentData.getData());
        assertEquals(new Date().getTime(), idCardBackDocumentData.getTimestampCreated().getTime(), TIMESTAMP_ASSERT_DELTA_MS);
    }

    private static SubmittedDocument buildSubmittedDocument(
            final MicroblinkDocumentVerificationProvider.DocumentVerificationData documentVerificationData
    ) {
        final var document = new SubmittedDocument();
        document.setDocumentId(documentVerificationData.documentId());
        document.setType(documentVerificationData.type());
        document.setSide(documentVerificationData.side());
        document.setPhoto(
                Image.builder()
                        .filename(documentVerificationData.image().getFilename())
                        .data(Arrays.clone(documentVerificationData.image().getData()))
                        .build()
        );

        return document;
    }

    private static MicroblinkDocumentVerificationProvider.DocumentVerificationData buildVerificationDataDocument(
            final String documentId,
            final String uploadId,
            final DocumentType type,
            final CardSide side,
            final String imageFilename,
            final byte[] imageData
    ) {
        final var image = Image.builder()
                .filename(imageFilename)
                .data(imageData)
                .build();

        return MicroblinkDocumentVerificationProvider.DocumentVerificationData.builder()
                .documentId(documentId)
                .uploadId(uploadId)
                .type(type)
                .side(side)
                .image(image)
                .build();
    }

    private static void assertStoredFaceImage(final ProcessedDocumentDataEntity entity) {
        assertDoesNotThrow(() -> UUID.fromString(entity.getId()));
        assertArrayEquals(FACE_PHOTO_DATA, entity.getData());
        assertEquals(ProcessedDocumentDataType.FACE_IMAGE, entity.getDataType());
        assertEquals(new Date().getTime(), entity.getTimestampCreated().getTime(), TIMESTAMP_ASSERT_DELTA_MS);
    }

    private static ProcessedDocumentDataEntity buildFacePhotoData() {
        final var entity = new ProcessedDocumentDataEntity();
        entity.setId(FACE_PHOTO_ID);
        entity.setData(FACE_PHOTO_DATA);
        entity.setTimestampCreated(new Date());
        entity.setDataType(ProcessedDocumentDataType.FACE_IMAGE);

        return entity;
    }

    private static List<DocumentVerificationEntity> buildDocumentVerifications(
            final List<MicroblinkDocumentVerificationProvider.DocumentVerificationData> verificationDocuments,
            final Set<DocumentResultEntity> documentResults
    ) {
        final var entities = new ArrayList<DocumentVerificationEntity>();

        for (final var verificationDocument : verificationDocuments) {
            final var entity = new DocumentVerificationEntity();
            entity.setId(UUID.randomUUID().toString());
            entity.setType(verificationDocument.type());
            entity.setSide(verificationDocument.side());
            entity.setUploadId(verificationDocument.uploadId());
            entity.setPhotoId(FACE_PHOTO_ID);
            entity.setResults(documentResults);
            entity.setTimestampCreated(new Date());

            entities.add(entity);
        }

        return entities;
    }

    private void assertResultForRejectResponse(final DocumentsSubmitResult result, final String microblinkResponseJson) throws JacksonException {
        assertEquals("Rejected documents: [id-card-front, id-card-back]", result.getRejectReason());
        assertNull(result.getErrorDetail());

        final var documentsResult = result.getResults();
        assertEquals(2, documentsResult.size());

        final var frontDocumentResult = documentsResult.stream()
                .filter(d -> DOCUMENT_ID_CARD_FRONT_ID.equals(d.getDocumentId()))
                .findFirst()
                .orElseThrow();

        final var expectedValidationResultJson = buildExpectedValidationResult(microblinkResponseJson);

        assertDoesNotThrow(() -> UUID.fromString(frontDocumentResult.getUploadId()));
        assertEquals("Rejected by provider", frontDocumentResult.getRejectReason());
        assertJsonEquals(expectedValidationResultJson, frontDocumentResult.getValidationResult());
        assertNull(frontDocumentResult.getErrorDetail());
        assertEquals(EXTRACTED_DATA_JSON, frontDocumentResult.getExtractedData());

        final var backDocumentResult = documentsResult.stream()
                .filter(d -> DOCUMENT_ID_CARD_BACK_ID.equals(d.getDocumentId()))
                .findFirst()
                .orElseThrow();

        assertDoesNotThrow(() -> UUID.fromString(backDocumentResult.getUploadId()));
        assertEquals("Rejected by provider", backDocumentResult.getRejectReason());
        assertJsonEquals(expectedValidationResultJson, backDocumentResult.getValidationResult());
        assertNull(backDocumentResult.getErrorDetail());
        assertEquals(EXTRACTED_DATA_JSON, backDocumentResult.getExtractedData());
    }

    private static String buildExpectedValidationResult(final String json) throws JacksonException {
        final var result = MICROBLINK_RESPONSE_IMAGE_PATTERN.matcher(json)
                .replaceAll("");

        return JsonMapper.builder().build().readTree(result).toString();
    }

    private void assertResultForPassResponse(final DocumentsSubmitResult result, final String microblinkResponseJson) throws JacksonException {
        assertNull(result.getRejectReason());
        assertNull(result.getErrorDetail());

        final var documentsResult = result.getResults();
        assertEquals(2, documentsResult.size());

        final var frontDocumentResult = documentsResult.stream()
                .filter(d -> DOCUMENT_ID_CARD_FRONT_ID.equals(d.getDocumentId()))
                .findFirst()
                .orElseThrow();

        final var expectedValidationResultJson = buildExpectedValidationResult(microblinkResponseJson);

        assertDoesNotThrow(() -> UUID.fromString(frontDocumentResult.getUploadId()));
        assertNull(frontDocumentResult.getRejectReason());
        assertJsonEquals(expectedValidationResultJson, frontDocumentResult.getValidationResult());
        assertNull(frontDocumentResult.getErrorDetail());
        assertEquals(EXTRACTED_DATA_JSON, frontDocumentResult.getExtractedData());

        final var backDocumentResult = documentsResult.stream()
                .filter(d -> DOCUMENT_ID_CARD_BACK_ID.equals(d.getDocumentId()))
                .findFirst()
                .orElseThrow();

        assertDoesNotThrow(() -> UUID.fromString(backDocumentResult.getUploadId()));
        assertNull(backDocumentResult.getRejectReason());
        assertJsonEquals(expectedValidationResultJson, backDocumentResult.getValidationResult());
        assertNull(backDocumentResult.getErrorDetail());
        assertEquals(EXTRACTED_DATA_JSON, backDocumentResult.getExtractedData());
    }

    private static void assertSavedProcessedDocumentData(final List<ProcessedDocumentDataEntity> entities) {
        assertEquals(2, entities.size());

        final var faceImage = entities.stream()
                .filter(it -> it.getDataType() == ProcessedDocumentDataType.FACE_IMAGE)
                .findFirst()
                .orElseThrow();

        assertDoesNotThrow(() -> UUID.fromString(faceImage.getId()));
        assertArrayEquals(FACE_PHOTO_DATA, faceImage.getData());
        assertEquals(new Date().getTime(), faceImage.getTimestampCreated().getTime(), TIMESTAMP_ASSERT_DELTA_MS);
        assertDoesNotThrow(() -> UUID.fromString(faceImage.getDocumentVerificationId()));

        final var documentImage = entities.stream()
                .filter(it -> it.getDataType() == ProcessedDocumentDataType.DOCUMENT_FRONT_SIDE)
                .findFirst()
                .orElseThrow();

        assertDoesNotThrow(() -> UUID.fromString(documentImage.getId()));
        assertArrayEquals(DOCUMENT_ID_CARD_FRONT_IMAGE_DATA, documentImage.getData());
        assertEquals(new Date().getTime(), documentImage.getTimestampCreated().getTime(), TIMESTAMP_ASSERT_DELTA_MS);
        assertDoesNotThrow(() -> UUID.fromString(documentImage.getDocumentVerificationId()));
    }

    private static DocumentVerificationProcessingOptions buildRequestOptions() {
        final var options = new DocumentVerificationProcessingOptions();
        options.setReturnImageFormat(ImageFormat.JPG);
        options.setReturnFaceImage(true);
        options.setReturnFullDocumentImage(true);
        return options;
    }

    private static void assertJsonEquals(final String expected, final String actual) {
        try {
            JSONAssert.assertEquals(expected, actual, true);
        } catch (JSONException e) {
            fail("JSON comparison failed", e);
        }
    }
}
