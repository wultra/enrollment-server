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
package com.wultra.app.onboardingserver.impl.service;

import com.wultra.app.enrollmentserver.model.enumeration.*;
import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.api.errorhandling.PresenceCheckException;
import com.wultra.app.onboardingserver.api.provider.PresenceCheckProvider;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.OnboardingProcessRepository;
import com.wultra.app.onboardingserver.common.database.ScaResultRepository;
import com.wultra.app.onboardingserver.common.database.SelfieRepository;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.IdentityVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.OnboardingProcessEntity;
import com.wultra.app.onboardingserver.common.database.entity.ScaResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.SelfieEntity;
import com.wultra.app.onboardingserver.common.errorhandling.IdentityVerificationException;
import com.wultra.app.onboardingserver.common.errorhandling.OnboardingProcessLimitException;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.app.onboardingserver.common.service.AuditService;
import com.wultra.app.onboardingserver.configuration.IdentityVerificationConfig;
import com.wultra.app.onboardingserver.errorhandling.PresenceCheckLimitException;
import com.wultra.app.onboardingserver.impl.service.document.DocumentProcessingService;
import com.wultra.app.onboardingserver.impl.service.internal.JsonSerializationService;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.*;

import static com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationPhase.PRESENCE_CHECK;
import static com.wultra.app.enrollmentserver.model.enumeration.IdentityVerificationStatus.*;

/**
 * Service implementing presence check.
 *
 * @author Lukas Lukovsky, lukas.lukovsky@wultra.com
 */
@Service
@AllArgsConstructor
@Slf4j
public class PresenceCheckService {

    private final IdentityVerificationConfig identityVerificationConfig;
    private final DocumentVerificationRepository documentVerificationRepository;
    private final DocumentProcessingService documentProcessingService;
    private final IdentityVerificationService identityVerificationService;
    private final JsonSerializationService jsonSerializationService;
    private final PresenceCheckProvider presenceCheckProvider;
    private final PresenceCheckLimitService presenceCheckLimitService;
    private final AuditService auditService;
    private final ImageProcessor imageProcessor;
    private final ScaResultRepository scaResultRepository;
    private final SelfieRepository selfieRepository;
    private final OnboardingEventService onboardingEventService;
    private final OnboardingProcessRepository onboardingProcessRepository;

    /**
     * Initializes presence check process.
     *
     * @param ownerId Owner identification.
     * @param processId Process identifier.
     * @return Session info with data needed to perform the presence check process
     * @throws DocumentVerificationException Thrown when an error during obtaining the user personal image occurred
     * @throws PresenceCheckException Thrown when an error during initializing the presence check occurred
     * @throws IdentityVerificationException Thrown when identity verification is invalid.
     * @throws PresenceCheckLimitException Thrown when presence check limit is exceeded.
     * @throws RemoteCommunicationException Thrown when communication with PowerAuth server fails.
     * @throws OnboardingProcessLimitException Thrown when maximum failed attempts for identity verification have been reached.
     */
    @Transactional
    public SessionInfo init(OwnerId ownerId, String processId)
            throws DocumentVerificationException, PresenceCheckException, IdentityVerificationException, PresenceCheckLimitException, RemoteCommunicationException, OnboardingProcessLimitException {

        presenceCheckLimitService.checkPresenceCheckMaxAttemptLimit(ownerId, processId);

        final IdentityVerificationEntity idVerification = fetchIdVerification(ownerId);

        initPresentCheckWithImage(ownerId, idVerification);
        return startPresenceCheck(ownerId, idVerification);
    }

    /**
     * Checks presence verification result.
     * <p>
     *     When is the presence check accepted the person image is submitted to document verification provider.
     * </p>
     *
     * @param ownerId Owner identifier.
     * @param identityVerification Identity verification entity.
     */
    @Transactional
    public PresenceCheckStatus checkPresenceVerification(final OwnerId ownerId, final IdentityVerificationEntity identityVerification) {
        logger.info("action: checkPresenceVerification, state: initiated, identityVerificationId: {}", identityVerification.getId());

        try {
            final var result = checkPresenceVerificationInternal(ownerId, identityVerification);
            logger.info("action: checkPresenceVerification, state: succeeded, identityVerificationId: {}, result: {}", identityVerification.getId(), result);
            return result;
        } catch (final PresenceCheckException | RemoteCommunicationException e) {
            logger.warn("action: checkPresenceVerification, state: failed, identityVerificationId: {}, exceptionMessage: {}", identityVerification.getId(), e.getMessage(), e);
            processFailedPresenceCheck(ownerId, identityVerification, e.getMessage());
            return PresenceCheckStatus.FAILED;
        }
    }

    private PresenceCheckStatus checkPresenceVerificationInternal(
            final OwnerId ownerId,
            final IdentityVerificationEntity idVerification) throws PresenceCheckException, RemoteCommunicationException {

        final SessionInfo sessionInfo = updateSessionInfo(ownerId, idVerification, Map.of(SessionInfo.ATTRIBUTE_TIMESTAMP_LAST_USED, ownerId.getTimestamp()));
        final PresenceCheckResult result = presenceCheckProvider.getResult(ownerId, sessionInfo);
        final String auditMessage = "Got presence check result: {}, rejectReason: {} for user: {}";
        if (result.getDetails() == null) {
            auditService.auditPresenceCheckProvider(idVerification, auditMessage, result.getStatus(), result.getRejectReason(), ownerId.getUserId());
        } else {
            auditService.auditPresenceCheckProviderResult(idVerification, createAuditDetails(result.getDetails()), auditMessage, result.getStatus(), result.getRejectReason(), ownerId.getUserId());
        }

        // Evaluate the result
        if (result.getStatus() != PresenceCheckStatus.ACCEPTED) {
            logger.info("Not accepted presence check, status: {}, {}", result.getStatus(), ownerId);
        } else {
            logger.debug("Processing a result of an accepted presence check, {}", ownerId);
        }

        storeSelfiePhoto(result.getPhoto(), idVerification);

        if (!documentProcessingService.shouldDocumentProviderStoreSelfie()) {
            logger.debug("Selfie will not be submitted to document provider, {}", ownerId);
        } else if (result.getPhoto() == null) {
            logger.warn("Missing person photo from presence verification, {}", ownerId);
        } else {
            logger.debug("Obtained a person photo from the presence verification, {}", ownerId);
            submitSelfiePhoto(ownerId, idVerification, result);
        }

        evaluatePresenceCheckResult(ownerId, idVerification, result);

        return result.getStatus();
    }

    private void storeSelfiePhoto(final Image image, final IdentityVerificationEntity idVerification) {
        final byte[] imageData = image == null ? null : image.getData();

        final SelfieEntity selfie = new SelfieEntity();
        selfie.setImage(imageData);
        selfie.setIdentityVerification(idVerification);
        selfie.setTimestampCreated(new Date());

        selfieRepository.save(selfie);
    }

    private void submitSelfiePhoto(final OwnerId ownerId, final IdentityVerificationEntity idVerification, final PresenceCheckResult result) {
        final Image photo = result.getPhoto();

        final SubmittedDocument submittedDoc = new SubmittedDocument();
        // TODO use different random id approach
        submittedDoc.setDocumentId(
                StringUtils.truncate("selfie-photo-" + ownerId.getActivationId(), 33) + "..."
        );
        submittedDoc.setPhoto(photo);
        submittedDoc.setType(DocumentType.SELFIE_PHOTO);

        final DocumentVerificationEntity docVerificationEntity = new DocumentVerificationEntity();
        docVerificationEntity.setActivationId(ownerId.getActivationId());
        docVerificationEntity.setIdentityVerification(idVerification);
        docVerificationEntity.setFilename(photo.getFilename());
        docVerificationEntity.setTimestampCreated(ownerId.getTimestamp());
        docVerificationEntity.setType(DocumentType.SELFIE_PHOTO);
        docVerificationEntity.setUsedForVerification(identityVerificationConfig.isVerifySelfieWithDocumentsEnabled());

        final DocumentSubmitResult documentSubmitResult =
                documentProcessingService.submitDocumentToProvider(ownerId, docVerificationEntity, submittedDoc);
        docVerificationEntity.setTimestampUploaded(ownerId.getTimestamp());
        docVerificationEntity.setUploadId(documentSubmitResult.getUploadId());

        documentVerificationRepository.save(docVerificationEntity);
    }

    /**
     * Cleans presence check data for the selected identity verification.
     *
     * @param ownerId Owner identification.
     * @param identityVerification Identity verification whose presence check data is removed.
     * @throws PresenceCheckException In case of business logic error.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    public void cleanup(final OwnerId ownerId, final IdentityVerificationEntity identityVerification) throws PresenceCheckException, RemoteCommunicationException {
        if (identityVerificationConfig.isPresenceCheckCleanupEnabled()) {
            selfieRepository.deleteAllByIdentityVerificationId(identityVerification.getId());

            presenceCheckProvider.cleanupIdentityData(ownerId, deserializeSessionInfo(identityVerification, ownerId));
            auditService.auditPresenceCheckProvider(identityVerification, "Clean up presence check data for user: {}", ownerId.getUserId());
        } else {
            logger.debug("Skipped cleanup of presence check data at the provider (not enabled), {}", ownerId);
        }
    }

    /**
     * Check if verify the presence with OTP is passed for given identity verification.
     *
     * @param identityVerification Identity verification.
     * @return {code true} if verify the presence with OTP is passed, {@code false} otherwise.
     */
    @Transactional(readOnly = true)
    public boolean isVerifyPresenceWithOtpPassed(final IdentityVerificationEntity identityVerification) {
        final ScaResultEntity scaResultEntity = scaResultRepository.findTopByIdentityVerificationOrderByTimestampCreatedDesc(identityVerification).orElse(null);
        if (scaResultEntity == null) {
            return false;
        }

        return scaResultEntity.getScaResult() == ScaResultEntity.Result.SUCCESS;
    }

    /**
     * Init presence check and upload upscaled image.
     *
     * @param ownerId Owner identification.
     * @param idVerification Verification identity.
     * @throws DocumentVerificationException When not able to find document image.
     * @throws PresenceCheckException In case of business logic error.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    private void initPresentCheckWithImage(final OwnerId ownerId, final IdentityVerificationEntity idVerification)
            throws PresenceCheckException, DocumentVerificationException, RemoteCommunicationException {

        if (!idVerification.isPresenceCheckInitialized()) {
            if (imageAlreadyUploaded(idVerification)) {
                logger.info("Image already uploaded, {}", ownerId);
                auditService.auditPresenceCheckProvider(idVerification, "Presence check initialization skipped for user: {}, image already uploaded", ownerId.getUserId());
                return;
            }

            final Optional<Image> photo = fetchTrustedPhoto(ownerId, idVerification);
            setIdentityDocumentReferences(ownerId, idVerification);
            presenceCheckProvider.initPresenceCheck(ownerId, photo.orElse(null));
            logger.info("Presence check initialized, {}", ownerId);
            updateSessionInfo(ownerId, idVerification, Map.of(SessionInfo.ATTRIBUTE_IMAGE_UPLOADED, true));
            storeExternalUserId(ownerId, idVerification);
            auditService.auditPresenceCheckProvider(idVerification, "Presence check initialized for user: {}", ownerId.getUserId());
        }
    }

    private void storeExternalUserId(final OwnerId ownerId, final IdentityVerificationEntity idVerification) {
        final OnboardingProcessEntity process = onboardingProcessRepository.findById(idVerification.getProcessId()).orElse(null);
        if (process == null) {
            logger.warn("Unable to store externalUserId - onboarding process not found, processId={}", idVerification.getProcessId());
            return;
        }

        final String externalUserId = presenceCheckProvider.getExternalUserId(ownerId);
        process.setExternalUserId(externalUserId);
        process.setTimestampLastUpdated(new Date());
        onboardingProcessRepository.save(process);
    }

    private Optional<Image> fetchTrustedPhoto(final OwnerId ownerId, final IdentityVerificationEntity idVerification) throws DocumentVerificationException, RemoteCommunicationException, PresenceCheckException {
        if (PresenceCheckProvider.TrustedPhotoSource.IMAGE == presenceCheckProvider.trustedPhotoSource()) {
            final Image photo = fetchTrustedPhotoFromDocumentVerifier(ownerId, idVerification);
            final Image upscaledPhoto = imageProcessor.upscaleImage(ownerId, photo, identityVerificationConfig.getMinimalSelfieWidth());
            return Optional.of(upscaledPhoto);
        } else {
           return Optional.empty();
        }
    }

    private void setIdentityDocumentReferences(final OwnerId ownerId, final IdentityVerificationEntity idVerification) throws DocumentVerificationException, PresenceCheckException {
        if (PresenceCheckProvider.TrustedPhotoSource.REFERENCE != presenceCheckProvider.trustedPhotoSource()) {
            return;
        }

        final List<DocumentVerificationEntity> docsWithPhoto = getDocsWithPhoto(idVerification, ownerId);
        final String primaryDocReference = getPreferredDocWithPhoto(docsWithPhoto, ownerId).getPhotoId();
        final List<String> otherDocsReferences = docsWithPhoto.stream()
                .map(DocumentVerificationEntity::getPhotoId)
                .filter(id -> !Objects.equals(id, primaryDocReference))
                .distinct().toList();

        updateSessionInfo(ownerId, idVerification, Map.of(SessionInfo.ATTRIBUTE_PRIMARY_DOCUMENT_REFERENCE, primaryDocReference,
                                                          SessionInfo.ATTRIBUTE_OTHER_DOCUMENTS_REFERENCES, otherDocsReferences));
    }

    /**
     * Starts new presence check process.
     *
     * @param ownerId Owner identification.
     * @param idVerification Verification identity.
     * @return Session info with data needed to perform the presence check process
     * @throws PresenceCheckException In case of business logic error.
     * @throws RemoteCommunicationException In case of remote communication error.
     */
    private SessionInfo startPresenceCheck(OwnerId ownerId, IdentityVerificationEntity idVerification) throws PresenceCheckException, RemoteCommunicationException {
        final SessionInfo sessionInfo = presenceCheckProvider.startPresenceCheck(ownerId);
        logger.info("Presence check started, {}", ownerId);
        auditService.auditPresenceCheckProvider(idVerification, "Presence check started for user: {}", ownerId.getUserId());

        final SessionInfo updatedSessionInfo = updateSessionInfo(ownerId, idVerification, sessionInfo.getSessionAttributes());

        return updatedSessionInfo;
    }

    /**
     * Selects person photo for the presence check process
     * @param ownerId Owner identification.
     * @param idVerification Verification identity.
     * @return Image with a person photography
     * @throws RemoteCommunicationException In case of remote communication error.
     * @throws DocumentVerificationException In case of business logic error.
     */
    protected Image fetchTrustedPhotoFromDocumentVerifier(final OwnerId ownerId, final IdentityVerificationEntity idVerification)
            throws DocumentVerificationException, RemoteCommunicationException {

        final List<DocumentVerificationEntity> docsWithPhoto = getDocsWithPhoto(idVerification, ownerId);
        final DocumentVerificationEntity preferredDocWithPhoto = getPreferredDocWithPhoto(docsWithPhoto, ownerId);
        logger.info("Selected {} as the source of person photo, {}", preferredDocWithPhoto, ownerId);
        final String photoId = preferredDocWithPhoto.getPhotoId();
        return identityVerificationService.getPhotoById(photoId, ownerId);
    }

    private List<DocumentVerificationEntity> getDocsWithPhoto(final IdentityVerificationEntity idVerification,
                                                                final OwnerId ownerId) throws DocumentVerificationException {
        final List<DocumentVerificationEntity> docsWithPhoto = documentVerificationRepository.findAllWithPhoto(idVerification);
        if (docsWithPhoto.isEmpty()) {
            throw new DocumentVerificationException("Unable to initialize presence check - missing person photo, " + ownerId);
        }

        docsWithPhoto.forEach(docWithPhoto ->
                Validate.notNull(docWithPhoto.getPhotoId(), "Expected photoId value in " + docWithPhoto)
        );

        return docsWithPhoto;
    }

    private DocumentVerificationEntity getPreferredDocWithPhoto(final List<DocumentVerificationEntity> docsWithPhoto, final OwnerId ownerId) {
        return DocumentVerificationEntity.filterPreferredDocumentWithPhoto(docsWithPhoto)
                .orElseGet(() -> {
                    logger.warn("Unable to select a preferred source of person photo, selecting the first one, {}", ownerId);
                    return docsWithPhoto.get(0);
                });
    }

    /**
     * Creates audit details containing the codes and only the failed signals;
     * {@code null}, {@code not_available}, {@code Good} and {@code Acceptable} are not failures.
     */
    static Map<String, Object> createAuditDetails(final PresenceCheckDetails details) {
        final PresenceCheckDetails.Signals signals = details.signals();
        final Map<String, Object> failedSignals = new LinkedHashMap<>();
        putIfFailed(failedSignals, "antiSpoofing", signals.antiSpoofing());
        putIfFailed(failedSignals, "matching", signals.matching());
        putIfFailed(failedSignals, "singleFaceFound", signals.singleFaceFound());
        putIfFailed(failedSignals, "faceConsistent", signals.faceConsistent());
        putIfFailed(failedSignals, "nsfw", signals.nsfw());

        final PresenceCheckDetails.FrameQuality quality = signals.frameQuality();
        if (quality != null) {
            final Map<String, Object> poorQuality = new LinkedHashMap<>();
            putIfPoor(poorQuality, "blur", quality.blur());
            putIfPoor(poorQuality, "pose", quality.pose());
            putIfPoor(poorQuality, "lighting", quality.lighting());
            if (!poorQuality.isEmpty()) {
                failedSignals.put("frameQuality", poorQuality);
            }
        }

        return Map.of(
                "failCategories", details.failCategories(),
                "feedbackCodes", details.feedbackCodes(),
                "signals", failedSignals);
    }

    private static void putIfFailed(final Map<String, Object> target, final String name, final Boolean value) {
        if (Boolean.FALSE.equals(value)) {
            target.put(name, false);
        }
    }

    private static void putIfPoor(final Map<String, Object> target, final String name, final String value) {
        if (PresenceCheckDetails.FrameQuality.POOR.equals(value)) {
            target.put(name, value);
        }
    }

    private void evaluatePresenceCheckResult(OwnerId ownerId,
                                             IdentityVerificationEntity idVerification,
                                             PresenceCheckResult result) {

        switch (result.getStatus()) {
            case ACCEPTED -> // The timestampFinished parameter is not set yet, there may be other steps ahead
                    saveScaResult(ScaResultEntity.Result.SUCCESS, idVerification, ownerId);
            case FAILED -> processFailedPresenceCheck(ownerId, idVerification, result.getErrorDetail());
            case REJECTED -> {
                idVerification.setRejectReason(IdentityVerificationEntity.PRESENCE_CHECK_REJECTED);
                idVerification.setRejectOrigin(RejectOrigin.PRESENCE_CHECK);
                idVerification.setTimestampFinished(ownerId.getTimestamp());
                logger.info("Presence check rejected, {}, rejectReason: '{}'", ownerId, result.getRejectReason());
                saveScaResult(ScaResultEntity.Result.FAILED, idVerification, ownerId);
            }
            default ->
                    throw new IllegalStateException(String.format("Unexpected presence check result status: %s, identity verification ID: %s",
                        result.getStatus(), idVerification.getId()));
        }

        publishEvent(idVerification, result);
    }

    private void publishEvent(final IdentityVerificationEntity idVerification, final PresenceCheckResult result) {
        onboardingEventService.publishPresenceCheckFinished(idVerification, result);
    }

    private void processFailedPresenceCheck(final OwnerId ownerId, final IdentityVerificationEntity idVerification, final String errorDetail) {
        idVerification.setErrorDetail(errorDetail);
        idVerification.setErrorOrigin(ErrorOrigin.PRESENCE_CHECK);
        idVerification.setTimestampFailed(ownerId.getTimestamp());
        logger.warn("Presence check failed, {}, errorDetail: '{}'", ownerId, errorDetail);
        saveScaResult(ScaResultEntity.Result.FAILED, idVerification, ownerId);
    }

    private void saveScaResult(final ScaResultEntity.Result presenceCheckResult, final IdentityVerificationEntity identityVerification, final OwnerId ownerId) {
        logger.debug("Saving SCA presence check result: {}, identity verification ID: {}, {}", presenceCheckResult, identityVerification.getId(), ownerId);
        final ScaResultEntity scaResultEntity = new ScaResultEntity();
        scaResultEntity.setPresenceCheckResult(presenceCheckResult);
        scaResultEntity.setIdentityVerification(identityVerification);
        scaResultEntity.setProcessId(identityVerification.getProcessId());
        scaResultEntity.setTimestampCreated(new Date());
        scaResultRepository.save(scaResultEntity);
    }

    /**
     * Fetches a current identity verification for presence check initialization
     * @param ownerId Owner identification.
     * @return Verification identity ready to be initialized for the presence check.
     * @throws PresenceCheckException When an error during validating the identity verification status occurred.
     */
    private IdentityVerificationEntity fetchIdVerification(OwnerId ownerId) throws PresenceCheckException {
        final IdentityVerificationEntity idVerification = identityVerificationService.findByOptional(ownerId).orElseThrow(() ->
                new PresenceCheckException("No identity verification entity found to initialize the presence check, " + ownerId));

        final IdentityVerificationPhase phase = idVerification.getPhase();
        final IdentityVerificationStatus status = idVerification.getStatus();

        if (phase == PRESENCE_CHECK && status == ACCEPTED) {
            throw new PresenceCheckException("The presence check is already accepted, not allowed to initialize it again, " + ownerId);
        } else if (phase == PRESENCE_CHECK && status == IN_PROGRESS) {
            logger.info("The presence check is currently in progress, ready to be initialized again, {}", ownerId);
        } else if (phase == PRESENCE_CHECK && status == REJECTED) {
            logger.info("The presence check is rejected, ready to be initialized again, {}", ownerId);
        } else if (phase != PRESENCE_CHECK) {
            throw new PresenceCheckException(String.format("The verification phase is %s but expected PRESENCE_CHECK, %s", phase, ownerId));
        } else if (status != NOT_INITIALIZED) {
            throw new PresenceCheckException(String.format("The verification status is %s but expected NOT_INITIALIZED, %s", status, ownerId));
        }

        return idVerification;
    }

    private SessionInfo updateSessionInfo(final OwnerId ownerId, final IdentityVerificationEntity identityVerification, final Map<String, Object> sessionAttributes) throws PresenceCheckException {
        final SessionInfo sessionInfo = deserializeSessionInfo(identityVerification, ownerId);
        sessionInfo.getSessionAttributes().putAll(sessionAttributes);
        identityVerification.setSessionInfo(jsonSerializationService.serialize(sessionInfo));
        return sessionInfo;
    }

    private SessionInfo deserializeSessionInfo(final IdentityVerificationEntity identityVerification, final OwnerId ownerId) throws PresenceCheckException {
        final String sessionInfoString = StringUtils.defaultIfEmpty(identityVerification.getSessionInfo(), "{}");
        final SessionInfo sessionInfo = jsonSerializationService.deserialize(sessionInfoString, SessionInfo.class);
        if (sessionInfo == null) {
            throw new PresenceCheckException("Unable to parse SessionInfo, identity verification ID: %s, %s".formatted(identityVerification.getId(), ownerId));
        }
        return sessionInfo;
    }

    private boolean imageAlreadyUploaded(final IdentityVerificationEntity identityVerification) {
        final String sessionInfoString = identityVerification.getSessionInfo();
        if (StringUtils.isEmpty(sessionInfoString)) {
            return false;
        }
        final SessionInfo sessionInfo = jsonSerializationService.deserialize(sessionInfoString, SessionInfo.class);
        return sessionInfo != null
                && !CollectionUtils.isEmpty(sessionInfo.getSessionAttributes())
                && Boolean.TRUE.equals(sessionInfo.getSessionAttributes().get(SessionInfo.ATTRIBUTE_IMAGE_UPLOADED));
    }
}
