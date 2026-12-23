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
import com.wultra.app.enrollmentserver.model.enumeration.DocumentVerificationStatus;
import com.wultra.app.enrollmentserver.model.enumeration.ProcessedDocumentDataType;
import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.common.database.DocumentResultRepository;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.ProcessedDocumentDataRepository;
import com.wultra.app.onboardingserver.common.database.entity.DocumentExtractedDataValue;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.ProcessedDocumentDataEntity;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.app.onboardingserver.provider.readid.ReadIdEvaluation.FailedCheck;
import com.wultra.app.onboardingserver.provider.readid.ReadIdRestApiService.UnsupportedImageException;
import lombok.Builder;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Serial;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.wultra.app.onboardingserver.common.logging.StructuredLogging.*;

/**
 * {@link DocumentVerificationProvider} for ReadID NFC document verification.
 * <p>
 * The mobile SDK reads the document chip into a ReadID session bound to the onboarding process. On submit, the session
 * is finished, read and evaluated, and the chip face image (DG2) is stored as the document photo. Only fixed failure
 * codes are stored and logged, never values of the session.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
@Builder
public class ReadIdDocumentVerificationProvider implements DocumentVerificationProvider {

    static final String ATTRIBUTE_ACCESS_TOKEN = "readid-access-token";
    static final String ATTRIBUTE_ACCESS_TOKEN_EXPIRES_IN = "readid-access-token-expires-in";
    static final String ATTRIBUTE_BASE_URL = "readid-base-url";
    static final String ATTRIBUTE_OPAQUE_ID = "readid-opaque-id";

    static final String PROVIDER_SESSION_REQUIRED = "PROVIDER_SESSION_REQUIRED";
    static final String SESSION_NOT_FOUND = "SESSION_NOT_FOUND";
    static final String FACE_IMAGE_UNSUPPORTED_FORMAT = "FACE_IMAGE_UNSUPPORTED_FORMAT";
    static final String FACE_IMAGE_MISMATCH = "FACE_IMAGE_MISMATCH";
    static final String READID_UNAVAILABLE = "READID_UNAVAILABLE";
    static final String READID_SESSION_BUSY = "READID_SESSION_BUSY";
    static final String READID_INVALID_RESPONSE = "READID_INVALID_RESPONSE";
    static final String EXTRACTED_DATA_MISSING_REASON = "Document data crosscheck failed, extracted data missing";

    private static final String ATTRIBUTE_PROCESS_ID = "processId";
    private static final String PROVIDER = "readid";
    private static final String BUSY = "BUSY";
    private static final int VERIFICATION_SCORE = 10;

    @NonNull
    private final ReadIdTokenProvider sdkTokenProvider;
    @NonNull
    private final String sdkBaseUrl;
    @NonNull
    private final ReadIdRestApiService restApiService;
    @NonNull
    private final ReadIdSessionEvaluator sessionEvaluator;
    @NonNull
    private final ReadIdExtractedDataParser extractedDataParser;
    @NonNull
    private final DocumentVerificationRepository documentVerificationRepository;
    @NonNull
    private final DocumentResultRepository documentResultRepository;
    @NonNull
    private final ProcessedDocumentDataRepository processedDocumentDataRepository;
    @NonNull
    private final ObjectMapper objectMapper;
    @NonNull
    private final ReadIdEvaluationSettings evaluationSettings;
    private final boolean extractedDataCheckEnabled;
    private final boolean deleteSessionEnabled;
    @NonNull
    private final RetryPolicy busyRetryPolicy;
    @NonNull
    private final Clock clock;

    @Override
    public boolean supportsProviderSession() {
        return true;
    }

    @Override
    public VerificationSdkInfo initVerificationSdk(final OwnerId ownerId, final Map<String, String> initAttributes)
            throws RemoteCommunicationException, DocumentVerificationException {

        final String processId = initAttributes == null ? null : initAttributes.get(ATTRIBUTE_PROCESS_ID);
        logger.info("Init verification sdk initiated", action("initVerificationSdk"), stateInitiated(), kv("provider", PROVIDER), kv("ownerId", ownerId), kv("processId", processId));

        if (!StringUtils.hasText(processId)) {
            logger.warn("Init verification sdk failed, missing process ID", action("initVerificationSdk"), stateFailed(), kv("provider", PROVIDER), kv("ownerId", ownerId));
            throw new DocumentVerificationException("Missing process ID");
        }

        final ReadIdToken token = sdkTokenProvider.getToken();
        final Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put(ATTRIBUTE_ACCESS_TOKEN, token.value());
        attributes.put(ATTRIBUTE_ACCESS_TOKEN_EXPIRES_IN, String.valueOf(token.expiresIn().toSeconds()));
        attributes.put(ATTRIBUTE_BASE_URL, sdkBaseUrl);
        attributes.put(ATTRIBUTE_OPAQUE_ID, processId);
        final VerificationSdkInfo sdkInfo = new VerificationSdkInfo(attributes);

        logger.info("Init verification sdk succeeded", action("initVerificationSdk"), stateSucceeded(), kv("provider", PROVIDER), kv("sdkInfo", sanitizeSdkInfo(sdkInfo)));
        return sdkInfo;
    }

    @Override
    public DocumentsSubmitResult checkDocumentUpload(final OwnerId id, final DocumentVerificationEntity document) {
        throw new UnsupportedOperationException("Method checkDocumentUpload is not supported by ReadID provider.");
    }

    /**
     * Verifies the ReadID session of the single submitted document. Rejects documents without a provider session,
     * failures of ReadID end as {@code FAILED} with a fixed error code. Photo storage errors propagate.
     * <p>
     * An accepted or rejected session bound to the process is deleted in ReadID after the submit transaction commits,
     * see {@link #deleteSessionAfterCommit(String, String)}.
     *
     * @param id owner identification
     * @param documents submitted documents, exactly one with a provider session ID is expected
     * @return submit result, never {@code null}
     */
    @Override
    public DocumentsSubmitResult submitDocuments(final OwnerId id, final List<SubmittedDocument> documents) {
        final DocumentsSubmitResult submitResult = new DocumentsSubmitResult();
        if (documents == null || documents.size() != 1 || !StringUtils.hasText(documents.get(0).getProviderSessionId())) {
            logger.warn("Submit documents rejected, provider session required", action("submitDocuments"), stateFailed(), kv("provider", PROVIDER), kv("ownerId", id), kv("code", PROVIDER_SESSION_REQUIRED));
            Optional.ofNullable(documents).orElse(List.of())
                    .forEach(document -> submitResult.getResults().add(rejectedWithoutSession(document, PROVIDER_SESSION_REQUIRED)));
            return submitResult;
        }

        final SubmittedDocument document = documents.get(0);
        final String sessionId;
        try {
            sessionId = ReadIdRestApiService.canonicalSessionId(document.getProviderSessionId());
        } catch (DocumentVerificationException e) {
            logger.warn("Submit documents rejected, invalid session ID", action("submitDocuments"), stateFailed(), kv("provider", PROVIDER), kv("documentId", document.getDocumentId()), kv("code", SESSION_NOT_FOUND));
            submitResult.getResults().add(rejectedWithoutSession(document, SESSION_NOT_FOUND));
            return submitResult;
        }

        logger.info("Submit documents initiated", action("submitDocuments"), stateInitiated(), kv("provider", PROVIDER), kv("ownerId", id), kv("documentId", document.getDocumentId()), kv("sessionId", sessionId));
        final VerifiedSession verified;
        try {
            verified = verifySession(document, sessionId);
        } catch (DocumentVerificationException e) {
            logger.warn("Submit documents rejected, session not found", action("submitDocuments"), stateFailed(), kv("provider", PROVIDER), kv("documentId", document.getDocumentId()), kv("sessionId", sessionId), kv("code", SESSION_NOT_FOUND));
            submitResult.getResults().add(rejectedWithoutSession(document, SESSION_NOT_FOUND));
            return submitResult;
        } catch (RemoteCommunicationException e) {
            return failed(submitResult, document, sessionId, READID_UNAVAILABLE, e);
        } catch (RuntimeException e) {
            return failed(submitResult, document, sessionId, READID_INVALID_RESPONSE, e);
        }
        if (verified == null) {
            return failed(submitResult, document, sessionId, READID_SESSION_BUSY, null);
        }

        final ReadIdEvaluation evaluation = verified.evaluation();

        final DocumentSubmitResult result = newResult(document);
        final ObjectNode resultJson = ReadIdResultJsonBuilder.toResultJson(verified.session(), evaluation);
        result.setValidationResult(resultJson.toString());
        submitResult.setAuditData(Map.of(document.getType(), resultJson));
        submitResult.getResults().add(result);

        if (evaluation.retryable()) {
            result.setErrorDetail(ReadIdSessionEvaluator.SESSION_NOT_FINISHED);
            result.setExtractedData(DocumentSubmitResult.NO_DATA_EXTRACTED);
        } else if (!evaluation.accepted()) {
            result.setRejectReason(DocumentVerificationEntity.REJECT_REASON_BY_PROVIDER);
            result.setExtractedData(DocumentSubmitResult.NO_DATA_EXTRACTED);
        } else {
            result.setExtractedData(verified.extractedData());
            final ProcessedDocumentDataEntity photo = processedDocumentDataRepository.save(faceImageEntity(document, verified.faceImage()));
            submitResult.setExtractedPhotoId(photo.getId());
        }

        logger.info("Submit documents finished", action("submitDocuments"), evaluation.retryable() ? stateFailed() : stateSucceeded(), kv("provider", PROVIDER), kv("documentId", document.getDocumentId()), kv("sessionId", sessionId),
                kv("accepted", evaluation.accepted()), kv("codes", failedCheckCodes(evaluation)), kv("errorDetail", result.getErrorDetail()));
        if (!evaluation.retryable() && !evaluation.foreign()) {
            deleteSessionAfterCommit(document.getDocumentId(), sessionId);
        }
        return submitResult;
    }

    /**
     * Deletes the ReadID session after the current transaction commits, so that the stored data never refer to a session
     * deleted before the commit. Best effort: a failure is only logged, an exception after the commit would fail the
     * already committed submit. Nothing is deleted on rollback, when deletion is disabled or without an active
     * transaction synchronization. Failed sessions stay for a retry and foreign sessions belong to another process,
     * so the caller does not schedule them.
     *
     * @param documentId document verification ID
     * @param sessionId canonical ReadID session ID
     */
    private void deleteSessionAfterCommit(final String documentId, final String sessionId) {
        if (!deleteSessionEnabled) {
            logger.debug("Delete session skipped, disabled", action("deleteSession"), kv("provider", PROVIDER), kv("documentId", documentId), kv("sessionId", sessionId));
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            logger.warn("Delete session skipped, no active transaction", action("deleteSession"), stateFailed(), kv("provider", PROVIDER), kv("documentId", documentId), kv("sessionId", sessionId));
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteSession(documentId, sessionId);
            }
        });
    }

    private void deleteSession(final String documentId, final String sessionId) {
        logger.info("Delete session initiated", action("deleteSession"), stateInitiated(), kv("provider", PROVIDER), kv("documentId", documentId), kv("sessionId", sessionId));
        try {
            restApiService.deleteSession(sessionId);
            logger.info("Delete session succeeded", action("deleteSession"), stateSucceeded(), kv("provider", PROVIDER), kv("documentId", documentId), kv("sessionId", sessionId));
        } catch (Exception e) {
            // best effort, the session expires in ReadID; the exception is not logged as it may carry the response body
            logger.warn("Delete session failed", action("deleteSession"), stateFailed(), kv("provider", PROVIDER), kv("documentId", documentId), kv("sessionId", sessionId),
                    kv("exception", e.getClass().getSimpleName()));
        }
    }

    /**
     * Finishes, reads and evaluates the session and downloads the face image of an accepted session.
     *
     * @return verified session, {@code null} when the session is still finishing after the timeout
     */
    private VerifiedSession verifySession(final SubmittedDocument document, final String sessionId)
            throws DocumentVerificationException, RemoteCommunicationException {
        ReadIdSessionView session = readSession(sessionId);
        if (!Objects.equals(document.getProcessId(), session.text("/opaqueId"))) {
            // a session of another process is never finished
            return new VerifiedSession(session, evaluate(session, sessionId, document), null, null);
        }
        restApiService.finishSession(sessionId);
        final Optional<ReadIdSessionView> finishedSession = awaitFinishedSession(sessionId);
        if (finishedSession.isEmpty()) {
            return null;
        }
        session = finishedSession.get();

        ReadIdEvaluation evaluation = evaluate(session, sessionId, document);
        if (!evaluation.accepted()) {
            return new VerifiedSession(session, evaluation, null, null);
        }

        final byte[] faceImage;
        try {
            faceImage = restApiService.getFaceImage(sessionId);
        } catch (UnsupportedImageException e) {
            logger.info("Face image format is not supported", action("submitDocuments"), kv("provider", PROVIDER), kv("sessionId", sessionId), kv("code", FACE_IMAGE_UNSUPPORTED_FORMAT));
            evaluation = withFailedCheck(evaluation, FACE_IMAGE_UNSUPPORTED_FORMAT, "Face image format is not supported");
            return new VerifiedSession(session, evaluation, null, null);
        }
        if (faceImage == null || faceImage.length == 0) {
            throw new IllegalStateException("Empty face image");
        }
        final Optional<FailedCheck> faceImageFailure = checkFaceImage(session, sessionId, faceImage);
        if (faceImageFailure.isPresent()) {
            evaluation = withFailedCheck(evaluation, faceImageFailure.get().code(), faceImageFailure.get().message());
            return new VerifiedSession(session, evaluation, null, null);
        }

        return new VerifiedSession(session, evaluation, extractedDataParser.parseExtractedData(session), faceImage);
    }

    /**
     * Checks that the downloaded face image can be decoded and has the size of the evaluated face image.
     *
     * @return failed check, empty when the face image is valid
     */
    private static Optional<FailedCheck> checkFaceImage(final ReadIdSessionView session, final String sessionId, final byte[] faceImage) {
        final BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(faceImage));
        } catch (IOException e) {
            logger.info("Face image cannot be decoded", action("submitDocuments"), kv("provider", PROVIDER), kv("sessionId", sessionId),
                    kv("code", FACE_IMAGE_UNSUPPORTED_FORMAT), kv("exception", e.getClass().getSimpleName()));
            return Optional.of(FailedCheck.builder().code(FACE_IMAGE_UNSUPPORTED_FORMAT).message("Face image cannot be decoded").build());
        }
        if (image == null) {
            logger.info("Face image cannot be decoded", action("submitDocuments"), kv("provider", PROVIDER), kv("sessionId", sessionId),
                    kv("code", FACE_IMAGE_UNSUPPORTED_FORMAT));
            return Optional.of(FailedCheck.builder().code(FACE_IMAGE_UNSUPPORTED_FORMAT).message("Face image cannot be decoded").build());
        }
        final JsonNode metadata = session.node(ReadIdSessionEvaluator.FACE_IMAGE_POINTER);
        if (metadata == null || image.getWidth() != metadata.path("width").intValue() || image.getHeight() != metadata.path("height").intValue()) {
            logger.info("Face image size does not match the session", action("submitDocuments"), kv("provider", PROVIDER), kv("sessionId", sessionId),
                    kv("code", FACE_IMAGE_MISMATCH));
            return Optional.of(FailedCheck.builder().code(FACE_IMAGE_MISMATCH).message("Face image size does not match the session").build());
        }
        return Optional.empty();
    }

    private ReadIdEvaluation evaluate(final ReadIdSessionView session, final String sessionId, final SubmittedDocument document) {
        return sessionEvaluator.evaluate(ReadIdEvaluationRequest.builder().session(session).requestedSessionId(sessionId)
                .processId(document.getProcessId()).requestedType(document.getType()).settings(evaluationSettings).build());
    }

    private ReadIdSessionView readSession(final String sessionId) throws DocumentVerificationException, RemoteCommunicationException {
        final JsonNode root = objectMapper.readTree(restApiService.getSession(sessionId));
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("Session response is not a JSON object");
        }
        return new ReadIdSessionView(root);
    }

    /**
     * Reads the finishing session repeatedly while it is busy, blocking the request thread as limited by the retry policy.
     *
     * @return finished session, empty when still busy after the timeout or when interrupted
     */
    private Optional<ReadIdSessionView> awaitFinishedSession(final String sessionId)
            throws DocumentVerificationException, RemoteCommunicationException {

        final long start = System.nanoTime();
        final AtomicInteger attemptCounter = new AtomicInteger();
        try {
            final ReadIdSessionView session = new RetryTemplate(busyRetryPolicy).execute(() -> readNotBusySession(sessionId, attemptCounter));
            logger.info("Session finish completed", action("submitDocuments"), kv("provider", PROVIDER), kv("sessionId", sessionId),
                    kv("attempt", attemptCounter.get()), kv("durationMs", Duration.ofNanos(System.nanoTime() - start).toMillis()));
            return Optional.of(session);
        } catch (RetryException e) {
            // RetryTemplate wraps every failure of the operation, not only the retried one
            final Throwable cause = e.getCause();
            if (cause instanceof SessionBusyException) {
                return Optional.empty();
            } else if (cause instanceof DocumentVerificationException documentVerificationException) {
                throw documentVerificationException;
            } else if (cause instanceof RemoteCommunicationException remoteCommunicationException) {
                throw remoteCommunicationException;
            } else if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            } else {
                throw new IllegalStateException("Reading the session failed", e);
            }
        }
    }

    private ReadIdSessionView readNotBusySession(final String sessionId, final AtomicInteger attemptCounter)
            throws DocumentVerificationException, RemoteCommunicationException, SessionBusyException {

        final int attempt = attemptCounter.incrementAndGet();
        logger.info("Read finished session initiated", action("readFinishedSession"), stateInitiated(), kv("provider", PROVIDER), kv("sessionId", sessionId), kv("attempt", attempt));
        try {
            final ReadIdSessionView session = readSession(sessionId);
            if (BUSY.equals(session.text("/finish"))) {
                throw new SessionBusyException();
            }
            logger.info("Read finished session succeeded", action("readFinishedSession"), stateSucceeded(), kv("provider", PROVIDER), kv("sessionId", sessionId), kv("attempt", attempt));
            return session;
        } catch (Exception e) {
            // the exception message is omitted on purpose: it may carry the response body
            logger.warn("Read finished session failed", action("readFinishedSession"), stateFailed(), kv("provider", PROVIDER), kv("sessionId", sessionId), kv("attempt", attempt),
                    kv("exception", e.getClass().getSimpleName()));
            throw e;
        }
    }

    private DocumentsSubmitResult failed(final DocumentsSubmitResult submitResult, final SubmittedDocument document,
                                         final String sessionId, final String errorDetail, final Exception exception) {
        logger.warn("Submit documents failed", action("submitDocuments"), stateFailed(), kv("provider", PROVIDER), kv("documentId", document.getDocumentId()), kv("sessionId", sessionId),
                kv("errorDetail", errorDetail), kv("exception", exception == null ? null : exception.getClass().getSimpleName()));
        final DocumentSubmitResult result = newResult(document);
        result.setErrorDetail(errorDetail);
        submitResult.getResults().add(result);
        return submitResult;
    }

    private static DocumentSubmitResult rejectedWithoutSession(final SubmittedDocument document, final String code) {
        final ReadIdEvaluation evaluation = ReadIdEvaluation.builder()
                .accepted(false)
                .retryable(false)
                .foreign(true)
                .failedChecks(List.of(FailedCheck.builder().code(code).message(code).build()))
                .build();
        final ObjectNode resultJson = ReadIdResultJsonBuilder.toResultJson(new ReadIdSessionView(JsonNodeFactory.instance.objectNode()), evaluation);
        final DocumentSubmitResult result = newResult(document);
        result.setRejectReason(DocumentVerificationEntity.REJECT_REASON_BY_PROVIDER);
        result.setValidationResult(resultJson.toString());
        result.setExtractedData(DocumentSubmitResult.NO_DATA_EXTRACTED);
        return result;
    }

    private static DocumentSubmitResult newResult(final SubmittedDocument document) {
        final DocumentSubmitResult result = new DocumentSubmitResult();
        result.setDocumentId(document.getDocumentId());
        result.setUploadId(UUID.randomUUID().toString());
        return result;
    }

    private static ReadIdEvaluation withFailedCheck(final ReadIdEvaluation evaluation, final String code, final String message) {
        final FailedCheck failedCheck = FailedCheck.builder().code(code).message(message).build();
        return ReadIdEvaluation.builder()
                .accepted(false)
                .retryable(false)
                .foreign(evaluation.foreign())
                .failedChecks(Stream.concat(evaluation.failedChecks().stream(), Stream.of(failedCheck)).toList())
                .build();
    }

    private static List<String> failedCheckCodes(final ReadIdEvaluation evaluation) {
        return evaluation.failedChecks().stream().map(FailedCheck::code).toList();
    }

    private ProcessedDocumentDataEntity faceImageEntity(final SubmittedDocument document, final byte[] faceImage) {
        final ProcessedDocumentDataEntity entity = new ProcessedDocumentDataEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setDataType(ProcessedDocumentDataType.FACE_IMAGE);
        entity.setDocumentVerificationId(document.getDocumentId());
        entity.setData(faceImage);
        entity.setTimestampCreated(Date.from(clock.instant()));
        return entity;
    }

    @Override
    public boolean shouldStoreSelfie() {
        return false;
    }

    /**
     * Verifies documents accepted at submit without a remote call, checking that names and date of birth of all
     * documents match when the extracted data check is enabled.
     *
     * @param id owner identification
     * @param uploadIds upload IDs of the documents
     * @return verification result, {@code FAILED} with a fixed error code on error, never throws
     */
    @Override
    public DocumentsVerificationResult verifyDocuments(final OwnerId id, final List<String> uploadIds) {
        final String verificationId = UUID.randomUUID().toString();
        logger.info("Verify documents initiated", action("verifyDocuments"), stateInitiated(), kv("provider", PROVIDER), kv("ownerId", id), kv("uploadIds", uploadIds), kv("verificationId", verificationId));
        try {
            final DocumentsVerificationResult result = verifyDocuments(uploadIds, verificationId);
            logger.info("Verify documents succeeded", action("verifyDocuments"), stateSucceeded(), kv("provider", PROVIDER), kv("verificationId", verificationId), kv("status", result.getStatus()));
            return result;
        } catch (DocumentVerificationException | RuntimeException e) {
            logger.warn("Verify documents failed", action("verifyDocuments"), stateFailed(), kv("provider", PROVIDER), kv("verificationId", verificationId),
                    kv("errorDetail", READID_INVALID_RESPONSE), kv("exception", e.getClass().getSimpleName()));
            return DocumentsVerificationResult.builder()
                    .status(DocumentVerificationStatus.FAILED)
                    .verificationId(verificationId)
                    .results(List.of())
                    .errorDetail(READID_INVALID_RESPONSE)
                    .build();
        }
    }

    private DocumentsVerificationResult verifyDocuments(final List<String> uploadIds, final String verificationId) throws DocumentVerificationException {
        final Map<String, DocumentVerificationEntity> documentsByUploadId = documentVerificationRepository.findAllByUploadIds(uploadIds).stream()
                .collect(Collectors.toMap(DocumentVerificationEntity::getUploadId, Function.identity()));

        final List<DocumentVerificationResult> results = new ArrayList<>();
        final List<DocumentExtractedDataValue> extractedData = new ArrayList<>();
        boolean extractedDataMissing = false;
        for (final String uploadId : uploadIds) {
            final DocumentVerificationEntity document = documentsByUploadId.get(uploadId);
            if (document == null) {
                throw new DocumentVerificationException("Document verification not found");
            }
            final DocumentResultEntity documentResult = documentResultRepository.findLatestResults(document.getId(), DocumentProcessingPhase.UPLOAD).stream()
                    .findFirst()
                    .orElse(null);
            final DocumentVerificationResult.DocumentVerificationResultBuilder result = DocumentVerificationResult.builder()
                    .uploadId(uploadId)
                    .verificationScore(VERIFICATION_SCORE);
            if (documentResult != null && documentResult.getExtractedData() != null) {
                result.verificationResult(documentResult.getVerificationResult())
                        .extractedData(documentResult.getExtractedData());
                extractedData.add(objectMapper.readValue(documentResult.getExtractedData(), DocumentExtractedDataValue.class));
            } else {
                extractedDataMissing = true;
            }
            results.add(result.build());
        }

        final DocumentsVerificationResult.DocumentsVerificationResultBuilder verificationResult = DocumentsVerificationResult.builder()
                .verificationId(verificationId)
                .results(results);
        if (extractedDataCheckEnabled && uploadIds.size() > 1 && extractedDataMissing) {
            // Fail closed: the documents cannot be cross-checked, a missing result is not a transient error to retry.
            logger.info("Document data crosscheck not possible, extracted data missing", action("verifyDocuments"), kv("provider", PROVIDER), kv("verificationId", verificationId));
            return verificationResult
                    .status(DocumentVerificationStatus.REJECTED)
                    .rejectReason(EXTRACTED_DATA_MISSING_REASON)
                    .build();
        }
        final List<String> failedFields = extractedDataCheckEnabled ? crosscheckFailedFields(extractedData) : List.of();
        if (failedFields.isEmpty()) {
            return verificationResult.status(DocumentVerificationStatus.ACCEPTED).build();
        }
        logger.info("Document data crosscheck failed", action("verifyDocuments"), kv("provider", PROVIDER), kv("verificationId", verificationId), kv("failedFields", failedFields));
        return verificationResult
                .status(DocumentVerificationStatus.REJECTED)
                .rejectReason("Document data crosscheck failed for fields: %s".formatted(failedFields))
                .build();
    }

    private static List<String> crosscheckFailedFields(final List<DocumentExtractedDataValue> documents) {
        if (documents.size() < 2) {
            return List.of();
        }
        final List<String> failedFields = new ArrayList<>();
        // A person may have a surname only, then no document has given names.
        final boolean noGivenNames = documents.stream().map(DocumentExtractedDataValue::givenNames).allMatch(ReadIdNameMatcher::isEmpty);
        if (!noGivenNames && !namesMatch(documents, DocumentExtractedDataValue::givenNames, true)) {
            failedFields.add("firstName");
        }
        if (!namesMatch(documents, DocumentExtractedDataValue::surname, false)) {
            failedFields.add("lastName");
        }
        final List<LocalDate> datesOfBirth = documents.stream().map(DocumentExtractedDataValue::dateOfBirth).distinct().toList();
        if (datesOfBirth.size() != 1 || datesOfBirth.contains(null)) {
            failedFields.add("dateOfBirth");
        }
        return failedFields;
    }

    /**
     * Whether the name field matches across all documents. The MRZ truncates the end of the name field, so a prefix
     * match is allowed for given names, and for the surname only when the document has no given names.
     */
    private static boolean namesMatch(final List<DocumentExtractedDataValue> documents,
                                      final Function<DocumentExtractedDataValue, String> field, final boolean givenNamesField) {
        for (int i = 0; i < documents.size(); i++) {
            for (int j = i + 1; j < documents.size(); j++) {
                final DocumentExtractedDataValue first = documents.get(i);
                final DocumentExtractedDataValue second = documents.get(j);
                if (!ReadIdNameMatcher.matches(field.apply(first), mayBeTruncated(first, givenNamesField),
                        field.apply(second), mayBeTruncated(second, givenNamesField))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean mayBeTruncated(final DocumentExtractedDataValue document, final boolean givenNamesField) {
        final boolean lastNameComponent = givenNamesField || !StringUtils.hasText(document.givenNames());
        return lastNameComponent && Boolean.TRUE.equals(document.nameFromMrz()) && ReadIdNameMatcher.isTruncatedMrzName(document.surname(), document.givenNames());
    }

    @Override
    public DocumentsVerificationResult getVerificationResult(final OwnerId id, final String verificationId) {
        throw new UnsupportedOperationException("Method getVerificationResult is not supported by ReadID provider.");
    }

    @Override
    public Image getPhoto(final String photoId) throws DocumentVerificationException {
        final ProcessedDocumentDataEntity photo = processedDocumentDataRepository.findById(photoId)
                .orElseThrow(() -> new DocumentVerificationException("Photo not found"));
        logger.info("Get photo succeeded", action("getPhoto"), stateSucceeded(), kv("provider", PROVIDER), kv("photoId", photoId));
        return Image.builder()
                .filename("FaceImage.jpg")
                .data(photo.getData())
                .build();
    }

    /**
     * No-op, the ReadID session is not deleted by upload ID, a submit of the same session ID by another process could otherwise delete the session of
     * the genuine process. Sessions bound to the process are deleted after the submit commits instead.
     */
    @Override
    public void cleanupDocuments(final OwnerId id, final List<String> uploadIds) {
        logger.debug("Cleanup of documents skipped", action("cleanupDocuments"), kv("provider", PROVIDER), kv("ownerId", id));
    }

    @Override
    public List<String> parseRejectionReasons(final DocumentResultEntity docResult) {
        return docResult == null ? List.of() : failedCheckCodes(docResult.getVerificationResult());
    }

    /**
     * Failed check codes of the stored ReadID result.
     *
     * @param verificationResult stored verification result
     * @return failed checks of type {@link DocumentVerificationDetail.Type#PROVIDER}, empty for a missing or foreign result
     */
    @Override
    public List<DocumentVerificationDetail> evaluateDetails(final String verificationResult) {
        return failedCheckCodes(verificationResult).stream()
                .map(code -> DocumentVerificationDetail.failedCheck(DocumentVerificationDetail.Type.PROVIDER, code))
                .toList();
    }

    private List<String> failedCheckCodes(final String verificationResult) {
        if (!StringUtils.hasText(verificationResult)) {
            return List.of();
        }
        try {
            final JsonNode failedChecks = objectMapper.readTree(verificationResult).path("evaluation").path("failedChecks");
            if (!failedChecks.isArray()) {
                return List.of();
            }
            return failedChecks.valueStream()
                    .map(check -> check.path("code"))
                    .filter(JsonNode::isString)
                    .map(JsonNode::asString)
                    .toList();
        } catch (RuntimeException e) {
            // the exception message is omitted on purpose: it may carry the verification result content
            logger.debug("Verification result is not a ReadID result", action("evaluateDetails"), kv("provider", PROVIDER), kv("exception", e.getClass().getSimpleName()));
            return List.of();
        }
    }

    private static String sanitizeSdkInfo(final VerificationSdkInfo sdkInfo) {
        final Map<String, String> attributes = new LinkedHashMap<>(sdkInfo.getAttributes());
        attributes.computeIfPresent(ATTRIBUTE_ACCESS_TOKEN, (key, value) -> "length:" + value.length());
        return new VerificationSdkInfo(attributes).toString();
    }

    private record VerifiedSession(
            ReadIdSessionView session,
            ReadIdEvaluation evaluation,
            String extractedData,
            byte[] faceImage) {
    }

    /**
     * Signals a session still being finished by ReadID, so that reading it is retried.
     */
    static final class SessionBusyException extends Exception {

        @Serial
        private static final long serialVersionUID = 1L;
    }
}
