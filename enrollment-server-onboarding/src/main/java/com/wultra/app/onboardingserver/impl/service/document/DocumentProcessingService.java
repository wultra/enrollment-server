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
package com.wultra.app.onboardingserver.impl.service.document;

import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentSubmitV2Request;
import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentVerifyRequest;
import com.wultra.app.enrollmentserver.model.enumeration.*;
import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.ErrorDetail;
import com.wultra.app.onboardingserver.common.database.entity.IdentityVerificationEntity;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.app.onboardingserver.common.service.AuditService;
import com.wultra.app.onboardingserver.configuration.IdentityVerificationConfig;
import com.wultra.app.onboardingserver.errorhandling.Base64DeserializationException;
import com.wultra.app.onboardingserver.errorhandling.DocumentSubmitException;
import com.wultra.app.onboardingserver.impl.service.OnboardingEventService;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.function.Predicate;

import static java.util.stream.Collectors.groupingBy;

/**
 * Service implementing document processing features.
 *
 * @author Lukas Lukovsky, lukas.lukovsky@wultra.com
 */
@Service
@Slf4j
@AllArgsConstructor
public class DocumentProcessingService {

    private final IdentityVerificationConfig identityVerificationConfig;

    private final DocumentVerificationRepository documentVerificationRepository;

    private final DocumentVerificationProvider documentVerificationProvider;

    private final AuditService auditService;

    private final OnboardingEventService onboardingEventService;

    /**
     * Submit identity-related documents for verification.
     * @param idVerification Identity verification entity.
     * @param request Document submit request.
     * @param ownerId Owner identification.
     * @return Document verification entities.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<DocumentVerificationEntity> submitDocuments(
            final IdentityVerificationEntity idVerification,
            final DocumentSubmitV2Request request,
            final OwnerId ownerId
    ) throws DocumentSubmitException {

        checkDocumentResubmit(ownerId, request);
        final var documentsByType = request.documents()
                .stream()
                .collect(groupingBy(DocumentSubmitV2Request.Document::type));

        final List<DocumentVerificationEntity> docVerifications = new ArrayList<>();
        for (var documentsOfSameType : documentsByType.values()) {
            final List<DocumentVerificationEntity> docVerificationsOfSameType = submitDocument(documentsOfSameType, idVerification, ownerId);
            docVerifications.addAll(docVerificationsOfSameType);
            // Successfully uploaded documents are published after verification by VerificationProcessingService.
            // Rejected or failed documents never enter verification, so they must be published here.
            if (docVerificationsOfSameType.stream().anyMatch(isDocumentRejectedOrFailed())) {
                onboardingEventService.publishDocumentVerificationFinished(docVerificationsOfSameType);
            }
        }
        return docVerifications;
    }

    /**
     * Submits a document uploaded by a provider SDK, identified by its provider session.
     * <p>
     * Runs in a new transaction, the document and the provider result are committed independently
     * of the outer process-lock transaction, same as {@link #submitDocuments}.
     * @return Document verification entity.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DocumentVerificationEntity submitProviderSession(
            final IdentityVerificationEntity idVerification,
            final DocumentVerifyRequest request,
            final OwnerId ownerId
    ) {
        final DocumentVerificationEntity docVerification = createDocumentVerification(
                ownerId, idVerification, request.type(), CardSide.FRONT, request.country(), null, null, request.providerSessionId());

        final SubmittedDocument submittedDocument = new SubmittedDocument();
        submittedDocument.setDocumentId(docVerification.getId());
        submittedDocument.setType(request.type());
        submittedDocument.setSide(CardSide.FRONT);
        submittedDocument.setProviderSessionId(request.providerSessionId());
        submittedDocument.setProcessId(idVerification.getProcessId());

        final List<DocumentVerificationEntity> docVerifications = List.of(docVerification);
        final DocumentsSubmitResult results = submitDocumentToProvider(List.of(submittedDocument), docVerifications, idVerification, ownerId);
        processSubmitResults(results, Map.of(docVerification.getId(), docVerification), ownerId);

        if (isDocumentRejectedOrFailed().test(docVerification)) {
            onboardingEventService.publishDocumentVerificationFinished(docVerifications);
        }
        return docVerification;
    }

    private static @NonNull Predicate<DocumentVerificationEntity> isDocumentRejectedOrFailed() {
        return document -> document.getStatus() == DocumentStatus.REJECTED || document.getStatus() == DocumentStatus.FAILED;
    }

    /**
     * Submit pages of a document to document verify provider.
     * @param documents submitted documents.
     * @param idVerification Identity verification entity.
     * @param ownerId Owner identification.
     * @return documents verification results
     */
    private List<DocumentVerificationEntity> submitDocument(
            final List<DocumentSubmitV2Request.Document> documents,
            final IdentityVerificationEntity idVerification,
            final OwnerId ownerId
    ) {
        final var docVerificationById = new HashMap<String, DocumentVerificationEntity>();

        final List<SubmittedDocument> submittedDocuments = new ArrayList<>();
        for (var document : documents) {
            final DocumentVerificationEntity docVerification = createDocumentVerification(ownerId, idVerification, document);

            docVerificationById.put(docVerification.getId(), docVerification);
            handleResubmit(ownerId, document.originalDocumentId(), docVerification);

            try {
                submittedDocuments.add(createSubmittedDocument(ownerId, document, docVerification));
            } catch (DocumentSubmitException e) {
                logger.warn("Document verification ID: {}, failed", docVerification.getId(), e);
                docVerification.setStatus(DocumentStatus.FAILED);
                docVerification.setErrorDetail(ErrorDetail.DOCUMENT_VERIFICATION_FAILED);
                docVerification.setErrorOrigin(ErrorOrigin.DOCUMENT_VERIFICATION);
                auditService.audit(docVerification, "Document verification failed for user: {}", ownerId.getUserId());
                return docVerificationById.values().stream().toList();
            }
        }

        final List<DocumentVerificationEntity> docVerificationsList = docVerificationById.values().stream().toList();
        final DocumentsSubmitResult results = submitDocumentToProvider(submittedDocuments, docVerificationsList, idVerification, ownerId);
        processSubmitResults(results, docVerificationById, ownerId);

        return docVerificationsList;
    }

    /**
     * Process submit results.
     * @param results Document submit result from provider.
     * @param docVerificationsMap To pair results with corresponding DocumentVerificationEntity.
     * @param ownerId Owner identification.
     */
    private void processSubmitResults(final DocumentsSubmitResult results,
                                      final Map<String, DocumentVerificationEntity> docVerificationsMap,
                                      final OwnerId ownerId) {

        for (final DocumentSubmitResult result : results.getResults()) {
            final DocumentVerificationEntity docVerification = docVerificationsMap.get(result.getDocumentId());
            processDocsSubmitResults(ownerId, docVerification, results, result);

            final DocumentResultEntity docResult = createDocumentResult(docVerification, result);
            docResult.setTimestampCreated(ownerId.getTimestamp());
            // The document verifications are managed entities, the results are persisted by the cascade on flush
            docVerification.addResult(docResult);
        }

        logger.debug("Processed submit result of documents {}, {}", docVerificationsMap.values(), ownerId);
    }

    /**
     * Validates resubmit parameters of DocumentSubmitRequest.
     * @param ownerId Owner identification.
     * @param request Request body.
     * @throws DocumentSubmitException If request is resubmit without original document ID, or is not resubmit with original document ID
     */
    private void checkDocumentResubmit(final OwnerId ownerId, final DocumentSubmitV2Request request) throws DocumentSubmitException {
        final boolean isResubmit = request.resubmit();
        for (var document : request.documents()) {
            final String originalDocumentId = document.originalDocumentId();
            if (isResubmit && StringUtils.isBlank(originalDocumentId)) {
                logger.debug("Request has resubmit flag but misses originalDocumentId {}, {}", document, ownerId);
                throw new DocumentSubmitException("Detected a resubmit request without specified originalDocumentId, %s".formatted(ownerId));
            } else if (!isResubmit && StringUtils.isNotBlank(originalDocumentId)) {
                logger.debug("Request has originalDocumentId but is not flagged as resubmit {}, {}", document, ownerId);
                throw new DocumentSubmitException("Detected a submit request with specified originalDocumentId=%s, %s".formatted(originalDocumentId, ownerId));
            }
        }
    }

    /**
     * Sets document with originalDocumentId as disposed. If passed originalDocumentId does not exist, no further action is taken.
     * @param ownerId Owner identification.
     * @param originalDocumentId Id of the original document.
     * @param docVerification Resubmitted document.
     */
    private void handleResubmit(final OwnerId ownerId, final String originalDocumentId, final DocumentVerificationEntity docVerification) {
        if (StringUtils.isBlank(originalDocumentId)) {
            logger.debug("Document {} is not a resubmit {}", docVerification, ownerId);
            return;
        }

        logger.debug("Document {} is a resubmit, {}", docVerification, ownerId);
        final Optional<DocumentVerificationEntity> originalDocOptional = documentVerificationRepository.findById(originalDocumentId);
        if (originalDocOptional.isEmpty()) {
            logger.warn("Missing previous DocumentVerificationEntity(originalDocumentId={}), {}", originalDocumentId, ownerId);
        } else {
            final DocumentVerificationEntity originalDoc = originalDocOptional.get();
            originalDoc.setStatus(DocumentStatus.DISPOSED);
            originalDoc.setUsedForVerification(false);
            originalDoc.setTimestampDisposed(ownerId.getTimestamp());
            originalDoc.setTimestampLastUpdated(ownerId.getTimestamp());
            logger.info("Replaced previous {} with new {}, {}", originalDoc, docVerification, ownerId);
            auditService.audit(docVerification, "Document replaced with new one for user: {}", ownerId.getUserId());
        }
    }

    /**
     * Pass all pages of a document to document verification provider at a single call.
     * @param submittedDocs Document pages to submit.
     * @param docVerifications Entities associated with the document pages to submit.
     * @param identityVerification Identity verification entity.
     * @param ownerId Owner identification.
     * @return document submit result
     * @see #submitDocumentToProvider(OwnerId, DocumentVerificationEntity, SubmittedDocument)
     */
    private DocumentsSubmitResult submitDocumentToProvider(final List<SubmittedDocument> submittedDocs,
                                                           final List<DocumentVerificationEntity> docVerifications,
                                                           final IdentityVerificationEntity identityVerification,
                                                           final OwnerId ownerId) {

        final List<String> docVerificationIds = docVerifications.stream().map(DocumentVerificationEntity::getId).toList();

        try {
            final DocumentsSubmitResult results = documentVerificationProvider.submitDocuments(ownerId, submittedDocs);
            logger.debug("Documents {} submitted to provider, {}", docVerifications, ownerId);
            auditService.auditDocumentVerificationProvider(identityVerification, "Submit documents for user: {}, document IDs: {}", ownerId.getUserId(), docVerificationIds);
            auditVerificationResponse(results, identityVerification, ownerId);
            return results;
        } catch (DocumentVerificationException | RemoteCommunicationException e) {
            logger.warn("Document verification ID: {}, failed", docVerificationIds, e);
            final DocumentsSubmitResult results = new DocumentsSubmitResult();
            submittedDocs.forEach(doc -> {
                final DocumentSubmitResult result = new DocumentSubmitResult();
                result.setDocumentId(doc.getDocumentId());
                result.setErrorDetail(e.getMessage());
                results.getResults().add(result);
            });
            return results;
        }

    }

    private void auditVerificationResponse(final DocumentsSubmitResult results, final IdentityVerificationEntity identityVerification, final OwnerId ownerId) {
        final String provider = identityVerificationConfig.getDocumentVerificationProvider();
        if (!CollectionUtils.isEmpty(results.getAuditData())) {
            for (var entry : results.getAuditData().entrySet()) {
                auditService.auditDocumentVerificationProvider(ownerId, identityVerification, entry.getValue(), "Document verification response, user: {}, provider: {}, documentType: {}", ownerId.getUserId(), provider, entry.getKey());
            }
        } else {
            logger.debug("No audit data available for document verification response, userId: {}, provider: {}", ownerId.getUserId(), provider);
        }
    }

    /**
     * Pass a single page of a document to document verification provider.
     *
     * @param submittedDoc Document page to submit.
     * @param docVerification Entity associated with the document page to submit.
     * @param ownerId Owner identification.
     * @return document submit result
     * @see #submitDocumentToProvider(List, List, IdentityVerificationEntity, OwnerId)
     */
    public DocumentSubmitResult submitDocumentToProvider(OwnerId ownerId, DocumentVerificationEntity docVerification, SubmittedDocument submittedDoc) {
        DocumentsSubmitResult docsSubmitResults;
        DocumentSubmitResult docSubmitResult;
        try {
            docsSubmitResults = documentVerificationProvider.submitDocuments(ownerId, List.of(submittedDoc));
            final IdentityVerificationEntity identityVerification = docVerification.getIdentityVerification();
            auditService.auditDocumentVerificationProvider(identityVerification, "Submit documents for user: {}, document ID: {}", ownerId.getUserId(), docVerification.getId());
            auditVerificationResponse(docsSubmitResults, identityVerification, ownerId);
            docSubmitResult = docsSubmitResults.getResults().get(0);
        } catch (DocumentVerificationException | RemoteCommunicationException e) {
            logger.warn("Document verification ID: {}, failed: {}", docVerification.getId(), e.getMessage(), e);
            docsSubmitResults = new DocumentsSubmitResult();
            docSubmitResult = new DocumentSubmitResult();
            docSubmitResult.setErrorDetail(e.getMessage());
        }

        processDocsSubmitResults(ownerId, docVerification, docsSubmitResults, docSubmitResult);
        return docSubmitResult;
    }

    public boolean shouldDocumentProviderStoreSelfie() {
        return documentVerificationProvider.shouldStoreSelfie();
    }

    /**
     * Pairs documents with two sides, front side will be linked to the back side and vice versa.
     * @param documents Documents to be checked on two sides linkin
     */
    @Transactional
    public void pairTwoSidedDocuments(List<DocumentVerificationEntity> documents) {
        for (DocumentVerificationEntity document : documents) {
            if (!document.getType().isTwoSided()) {
                continue;
            }
            documents.stream()
                    .filter(item -> item.getType() == document.getType())
                    .filter(item -> item.getSide() != document.getSide())
                    .forEach(item -> {
                        logger.debug("Found other side {} for {}", item, document);
                        item.setOtherSideId(document.getId());
                        documentVerificationRepository.setOtherDocumentSide(item.getId(), document.getId());
                    });
        }
    }

    private DocumentResultEntity createDocumentResult(
            DocumentVerificationEntity docVerificationEntity,
            DocumentSubmitResult docSubmitResult) {
        DocumentResultEntity entity = new DocumentResultEntity();
        entity.setErrorDetail(docVerificationEntity.getErrorDetail());
        entity.setErrorOrigin(docVerificationEntity.getErrorOrigin());
        entity.setExtractedData(docSubmitResult.getExtractedData());
        entity.setPhase(DocumentProcessingPhase.UPLOAD);
        entity.setRejectReason(docVerificationEntity.getRejectReason());
        entity.setRejectOrigin(docVerificationEntity.getRejectOrigin());
        entity.setVerificationResult(docSubmitResult.getValidationResult());
        return entity;
    }

    private DocumentVerificationEntity createDocumentVerification(OwnerId ownerId, IdentityVerificationEntity identityVerification, DocumentSubmitV2Request.Document document) {
        return createDocumentVerification(ownerId, identityVerification, document.type(), document.side(), document.country(),
                document.filename(), document.originalDocumentId(), null);
    }

    private DocumentVerificationEntity createDocumentVerification(
            final OwnerId ownerId,
            final IdentityVerificationEntity identityVerification,
            final DocumentType type,
            final CardSide side,
            final String country,
            final String filename,
            final String originalDocumentId,
            final String providerSessionId) {
        DocumentVerificationEntity entity = new DocumentVerificationEntity();
        entity.setActivationId(ownerId.getActivationId());
        entity.setIdentityVerification(identityVerification);
        entity.setFilename(filename);
        entity.setOriginalDocumentId(originalDocumentId);
        entity.setSide(side);
        entity.setType(type);
        entity.setCountry(country);
        entity.setProviderSessionId(providerSessionId);
        entity.setStatus(DocumentStatus.UPLOAD_IN_PROGRESS);
        entity.setTimestampCreated(ownerId.getTimestamp());
        entity.setUsedForVerification(true);
        final DocumentVerificationEntity saveEntity = documentVerificationRepository.save(entity);
        logger.debug("Created {} for {}", saveEntity, ownerId);
        auditService.auditDebug(entity, "Document created for user: {}", ownerId.getUserId());
        return saveEntity;
    }

    private SubmittedDocument createSubmittedDocument(
            OwnerId ownerId,
            DocumentSubmitV2Request.Document document,
            DocumentVerificationEntity docVerification) throws DocumentSubmitException {
        final Image photo = Image.builder()
                .filename(document.filename())
                .build();

        SubmittedDocument submittedDoc = new SubmittedDocument();
        submittedDoc.setDocumentId(docVerification.getId());
        submittedDoc.setPhoto(photo);
        submittedDoc.setSide(document.side());
        submittedDoc.setType(document.type());

        final var documentData = Optional.ofNullable(document.data())
                .map(DocumentProcessingService::decodeBase64Data)
                .orElseThrow(() ->new DocumentSubmitException(String.format("Missing %s in data, %s", document, ownerId)));

        photo.setData(documentData);

        return submittedDoc;
    }

    private static byte[] decodeBase64Data(final String base64Data) {
        try {
            return Base64.getDecoder().decode(base64Data);
        } catch (final RuntimeException e) {
            throw new Base64DeserializationException("Invalid base64 data", e);
        }
    }

    private void processDocsSubmitResults(
            final OwnerId ownerId,
            final DocumentVerificationEntity docVerification,
            final DocumentsSubmitResult docsSubmitResults,
            final DocumentSubmitResult docSubmitResult) {

        docVerification.setUploadId(docSubmitResult.getUploadId());
        docVerification.setProviderName(identityVerificationConfig.getDocumentVerificationProvider());

        if (StringUtils.isNotBlank(docSubmitResult.getErrorDetail())) {
            docVerification.setStatus(DocumentStatus.FAILED);
            docVerification.setErrorDetail(ErrorDetail.DOCUMENT_VERIFICATION_FAILED);
            docVerification.setErrorOrigin(ErrorOrigin.DOCUMENT_VERIFICATION);
            logger.info("Document verification ID: {}, failed: {}, {}",
                    docVerification.getId(), docSubmitResult.getErrorDetail(), ownerId);
            auditService.audit(docVerification, "Document verification failed for user: {}, detail: {}", ownerId.getUserId(), docSubmitResult.getErrorDetail());
        } else if (StringUtils.isNotBlank(docSubmitResult.getRejectReason())) {
            docVerification.setStatus(DocumentStatus.REJECTED);
            docVerification.setRejectReason(docSubmitResult.getRejectReason());
            docVerification.setRejectOrigin(RejectOrigin.DOCUMENT_VERIFICATION);
            logger.info("Document verification ID: {}, rejected: {}, {}",
                    docVerification.getId(), docSubmitResult.getRejectReason(), ownerId);
            auditService.audit(docVerification, "Document verification rejected for user: {}, reason: {}", ownerId.getUserId(), docSubmitResult.getRejectReason());
        } else {
            docVerification.setPhotoId(docsSubmitResults.getExtractedPhotoId());
            if (docVerification.getTimestampUploaded() == null) {
                docVerification.setTimestampUploaded(ownerId.getTimestamp());
            }

            if (docVerification.getType() == DocumentType.SELFIE_PHOTO) {
                final DocumentStatus status = identityVerificationConfig.isVerifySelfieWithDocumentsEnabled() ? DocumentStatus.VERIFICATION_PENDING : DocumentStatus.ACCEPTED;
                docVerification.setStatus(status);
                logger.info("Document selfie changed status to {}, {}", status, ownerId);
                auditService.audit(docVerification, "Document selfie changed status to {} for user: {}", status, ownerId.getUserId());
            } else if (docSubmitResult.getExtractedData() == null) { // only finished upload contains extracted data
                docVerification.setStatus(DocumentStatus.UPLOAD_IN_PROGRESS);
                logger.info("Document upload ID: {} in progress, {}", docSubmitResult.getUploadId(), ownerId);
                auditService.auditDebug(docVerification, "Document upload in progress for user: {}", ownerId.getUserId());
            } else { // no document verification during upload, wait for the final all documents verification
                docVerification.setStatus(DocumentStatus.VERIFICATION_PENDING);
                logger.info("Document upload ID: {} verification pending, {}", docSubmitResult.getUploadId(), ownerId);
                auditService.audit(docVerification, "Document verification pending for user: {}", ownerId.getUserId());
            }
        }
    }

}
