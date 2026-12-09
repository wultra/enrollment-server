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
package com.wultra.app.onboardingserver.docverify.mock.provider;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentVerificationStatus;
import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.docverify.mock.MockConst;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mock implementation of the {@link DocumentVerificationProvider}
 */
@ConditionalOnProperty(value = "enrollment-server-onboarding.document-verification.provider", havingValue = "mock", matchIfMissing = true)
@Component
@Slf4j
public class WultraMockDocumentVerificationProvider implements DocumentVerificationProvider {

    private static final String SELFIE_PHOTO_PATH = "/images/specimen_photo.jpg";

    private static final List<DocumentType> DOCUMENT_TYPES_WITH_EXTRACTED_PHOTO =
            List.of(DocumentType.DRIVING_LICENSE, DocumentType.ID_CARD, DocumentType.PASSPORT);

    private final Cache<String, List<String>> verificationUploadIds;

    private final Cache<String, DocumentSubmitResult> submittedDocs;

    @Value("${enrollment-server.document-verification.mock.asyncProcessingEnabled:false}")
    private boolean asyncProcessingEnabled;

    public WultraMockDocumentVerificationProvider() {
        logger.warn("Using mocked version of {}", DocumentVerificationProvider.class.getName());

        // TODO (racansky, 2024-01-04) consider removing Caffeine dependency and replace it by simple LinkedHashMap#removeEldestEntry
        submittedDocs = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofHours(1))
                .build();

        verificationUploadIds = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofHours(1))
                .build();
    }

    @Override
    public DocumentsSubmitResult checkDocumentUpload(OwnerId id, DocumentVerificationEntity document) {
        DocumentsSubmitResult result = new DocumentsSubmitResult();
        if (DOCUMENT_TYPES_WITH_EXTRACTED_PHOTO.contains(document.getType())) {
            // set extracted photo id only on a relevant documents submit
            result.setExtractedPhotoId("extracted-photo-id");
        }
        List<DocumentSubmitResult> results;
        DocumentSubmitResult docSubmitResult = submittedDocs.getIfPresent(document.getUploadId());
        if (docSubmitResult == null) {
            results = Collections.emptyList();
        } else {
            results = List.of(docSubmitResult);
            if (document.getFilename().contains("random")) {
                docSubmitResult.setExtractedData(DocumentSubmitResult.NO_DATA_EXTRACTED);
            } else if (document.getSide() != null && !document.getFilename().contains(document.getSide().name().toLowerCase())) {
                docSubmitResult.setRejectReason("Different document side than expected");
            } else if (document.getType() != null && !document.getFilename().contains(document.getType().name().toLowerCase())) {
                docSubmitResult.setRejectReason("Different document type than expected");
            } else if (docSubmitResult.getExtractedData() == null) {
                docSubmitResult.setExtractedData("{\"extracted\": { \"data\": \"" + document.getUploadId() + "\" } }");
            }
        }
        result.setResults(results);

        logger.info("Mock - check document upload, {}", id);
        return result;
    }

    @Override
    public DocumentsSubmitResult submitDocuments(OwnerId id, List<SubmittedDocument> documents) throws DocumentVerificationException {
        if (documents.stream().anyMatch(doc -> doc.getProviderSessionId() == null && "throw.exception".equals(doc.getPhoto().getFilename()))) {
            throw new DocumentVerificationException("Filename to throw an exception is present in documents.");
        }

        final List<DocumentSubmitResult> submitResults = documents.stream()
                .map(this::toDocumentSubmitResult)
                .toList();

        final DocumentsSubmitResult result = new DocumentsSubmitResult();
        if (documents.stream().anyMatch(doc -> DOCUMENT_TYPES_WITH_EXTRACTED_PHOTO.contains(doc.getType()))) {
            // set extracted photo id only on a relevant documents submit
            result.setExtractedPhotoId("extracted-photo-id");
        }
        result.setResults(submitResults);
        submitResults.forEach(submitResult ->
                submittedDocs.put(submitResult.getUploadId(), submitResult));

        logger.info("Mock - submitted documents, asyncProcessingEnabled={}, {}", asyncProcessingEnabled, id);
        return result;
    }

    @Override
    public boolean supportsProviderSession() {
        return true;
    }

    @Override
    public boolean shouldStoreSelfie() {
        return true;
    }

    @Override
    public DocumentsVerificationResult verifyDocuments(OwnerId id, List<String> uploadIds) {
        final String verificationId = UUID.randomUUID().toString();
        verificationUploadIds.put(verificationId, uploadIds);

        logger.info("Mock - verifying documents uploadIds={}, asyncProcessingEnabled={}, {}", uploadIds, asyncProcessingEnabled, id);

        if (asyncProcessingEnabled) {
            return DocumentsVerificationResult.builder()
                    .status(DocumentVerificationStatus.IN_PROGRESS)
                    .verificationId(verificationId)
                    .build();
        } else {
            return createSuccessfulDocumentsVerificationResult(verificationId, uploadIds);
        }
    }

    @Override
    public DocumentsVerificationResult getVerificationResult(OwnerId id, String verificationId) {
        logger.info("Mock - getting verification result verificationId={}, {}", verificationId, id);
        final List<String> uploadIds = verificationUploadIds.getIfPresent(verificationId);
        if (uploadIds == null) {
            return DocumentsVerificationResult.builder()
                    .status(DocumentVerificationStatus.FAILED)
                    .errorDetail("not existing verificationId: " + verificationId)
                    .build();
        } else {
            return createSuccessfulDocumentsVerificationResult(verificationId, uploadIds);
        }
    }

    private static DocumentsVerificationResult createSuccessfulDocumentsVerificationResult(final String verificationId, final List<String> uploadIds) {
        final List<DocumentVerificationResult> verificationResults = uploadIds.stream()
                .map(WultraMockDocumentVerificationProvider::createDocumentVerificationResult)
                .toList();

        return DocumentsVerificationResult.builder()
                .results(verificationResults)
                .status(DocumentVerificationStatus.ACCEPTED)
                .verificationId(verificationId)
                .build();
    }

    private static DocumentVerificationResult createDocumentVerificationResult(final String uploadId) {
        return DocumentVerificationResult.builder()
                .extractedData("{\"extracted\": \"data-" + uploadId + "\"}")
                .uploadId(uploadId)
                .verificationResult("{\"verificationResult\": \"data-" + uploadId + "\"}")
                .verificationScore(10)
                .build();
    }

    @Override
    public Image getPhoto(String photoId) throws DocumentVerificationException {
        final Image photo = Image.builder()
                .data(readFile())
                .filename("id_photo.jpg")
                .build();

        logger.info("Mock - getting photoId={} from document verification", photoId);
        return photo;
    }

    private static byte[] readFile() throws DocumentVerificationException {
        try (final InputStream inputStream = WultraMockDocumentVerificationProvider.class.getResourceAsStream(SELFIE_PHOTO_PATH)) {
            Assert.state(inputStream != null, "Unable to read image");
            return inputStream.readAllBytes();
        } catch (IOException e) {
            throw new DocumentVerificationException("Unable to read image", e);
        }
    }

    @Override
    public void cleanupDocuments(OwnerId id, List<String> uploadIds) {
        logger.info("Mock - cleaned up documents uploadIds={}, {}", uploadIds, id);
    }

    @Override
    public List<String> parseRejectionReasons(DocumentResultEntity docResult) {
        if (docResult.getVerificationResult() != null && docResult.getVerificationResult().contains("rejected")) {
            return List.of("Rejection reason");
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    public VerificationSdkInfo initVerificationSdk(OwnerId id, Map<String, String> initAttributes) {
        String sdkInitResponse = UUID.randomUUID().toString();
        VerificationSdkInfo verificationSdkInfo = new VerificationSdkInfo();
        verificationSdkInfo.getAttributes().put(MockConst.SDK_INIT_RESPONSE, sdkInitResponse);

        logger.info("Mock - initialized verification SDK, {}", id);

        return verificationSdkInfo;
    }

    private DocumentSubmitResult toDocumentSubmitResult(final SubmittedDocument document) {
        final String docId = document.getDocumentId() != null ? document.getDocumentId() : UUID.randomUUID().toString();
        final DocumentSubmitResult submitResult = new DocumentSubmitResult();
        submitResult.setDocumentId(docId);

        final String uploadedDocId;
        if (docId.startsWith("upload")) {
            uploadedDocId = docId;
        } else {
            uploadedDocId = StringUtils.truncate("uploaded-" + docId, 33) + "...";
        }
        submitResult.setUploadId(uploadedDocId);
        submitResult.setValidationResult("{\"validationResult\": { \"data\": \"" + docId + "\" } }");

        if (document.getProviderSessionId() != null) {
            if (document.getProviderSessionId().contains("reject")) {
                submitResult.setRejectReason("Rejected by mock provider session");
            } else {
                submitResult.setExtractedData("{\"extracted\": \"data-" + uploadedDocId + "\"}");
            }
        } else if (!asyncProcessingEnabled) {
            final String filename = document.getPhoto().getFilename();
            if (document.getSide() != null && !filename.contains(document.getSide().name().toLowerCase())) {
                submitResult.setRejectReason("Different document side than expected");
            } else if (document.getType() != null && document.getType() != DocumentType.SELFIE_PHOTO && !filename.contains(document.getType().name().toLowerCase())) {
                submitResult.setRejectReason("Different document type than expected");
            } else {
                submitResult.setExtractedData("{\"extracted\": \"data-" + uploadedDocId + "\"}");
            }
        }

        return submitResult;
    }

}
