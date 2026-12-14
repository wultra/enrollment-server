/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2022 Wultra s.r.o.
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
package com.wultra.app.onboardingserver.common.service;

import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.IdentityVerificationEntity;
import com.wultra.app.onboardingserver.common.database.entity.OnboardingOtpEntity;
import com.wultra.app.onboardingserver.common.database.entity.OnboardingProcessEntity;
import com.wultra.core.audit.base.Audit;
import com.wultra.core.audit.base.model.AuditDetail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Service implementing audit functionality.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Service
public class AuditService {

    private static final String IDENTITY_VERIFICATION_ID = "identityVerificationId";
    private static final String PROCESS_ID = "processId";
    private static final String ACTIVATION_ID = "activationId";
    private static final String TARGET_ACTIVATION_ID = "targetActivationId";
    private static final String USER_ID = "userId";
    private static final String OTP_ID = "otpId";
    private static final String DOCUMENT_ID = "documentId";
    private static final String DOCUMENT_VERIFICATION_ID = "documentVerificationId";
    private static final String DOCUMENT_RESPONSE_JSON = "documentResponseJson";
    private static final String DETAILS = "details";

    private final Audit audit;

    @Autowired
    public AuditService(final Audit audit) {
        this.audit = audit;
    }

    /**
     * Audit the given process at info level.
     *
     * @param process process to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final OnboardingProcessEntity process, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.PROCESS, process, null)
                .subjectId(process.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the given process and the identity verification at info level.
     *
     * @param process process to audit
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final OnboardingProcessEntity process, final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.PROCESS, process, identityVerification.getId())
                .subjectId(process.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the given otp and the identity verification at info level.
     *
     * @param otp otp to audit
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final OnboardingOtpEntity otp, final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetail(otp, identityVerification);
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the given otp at info level.
     *
     * @param otp otp to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final OnboardingOtpEntity otp, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetail(otp);
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the given otp at debug level.
     *
     * @param otp otp to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditDebug(final OnboardingOtpEntity otp, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetail(otp);
        audit.debug(message, auditDetail, args);
    }

    /**
     * Audit the given document verification at info level.
     *
     * @param documentVerification document verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final DocumentVerificationEntity documentVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetail(documentVerification);
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the given document verification at debug level.
     *
     * @param documentVerification document verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditDebug(final DocumentVerificationEntity documentVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetail(documentVerification);
        audit.debug(message, auditDetail, args);
    }

    /**
     * Audit the given identity verification at info level.
     *
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void audit(final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.IDENTITY_VERIFICATION, identityVerification)
                .subjectId(identityVerification.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit document verification provider the given identity verification at info level.
     *
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditDocumentVerificationProvider(final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.DOCUMENT_VERIFICATION_PROVIDER, identityVerification)
                .subjectId(identityVerification.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit presence check provider with the given identity verification at info level.
     *
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditPresenceCheckProvider(final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.PRESENCE_CHECK_PROVIDER, identityVerification)
                .subjectId(identityVerification.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the presence check provider result with diagnostic details at info level.
     *
     * @param identityVerification identity verification
     * @param details diagnostic details of the result, list of items with {@code type}, {@code code} and {@code message}
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditPresenceCheckProvider(
            final IdentityVerificationEntity identityVerification,
            final List<Map<String, String>> details,
            final String message,
            final Object... args) {

        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.PRESENCE_CHECK_PROVIDER, identityVerification)
                .subjectId(identityVerification.getId())
                .param(DETAILS, details)
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit the activation specified by the given process at info level.
     *
     * @param process process to audit
     * @param activationId activation ID used as audit subject ID
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditActivation(final OnboardingProcessEntity process, final String activationId, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.ACTIVATION, process, null)
                .subjectId(activationId)
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit calling onboarding provider for the given process at info level.
     *
     * @param process process to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditOnboardingProvider(final OnboardingProcessEntity process, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.ONBOARDING_PROVIDER, process, null)
                .subjectId(process.getId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit calling onboarding provider for the given process at debug level.
     *
     * @param process process to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditOnboardingProviderDebug(final OnboardingProcessEntity process, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.ONBOARDING_PROVIDER, process, null)
                .subjectId(process.getId())
                .build();
        audit.debug(message, auditDetail, args);
    }

    /**
     * Audit calling onboarding provider for the given identity verification at info level.
     *
     * @param identityVerification identity verification to audit
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditOnboardingProvider(final IdentityVerificationEntity identityVerification, final String message, final Object... args) {
        final AuditDetail auditDetail = createAuditDetailBuilder(AuditType.ONBOARDING_PROVIDER, identityVerification)
                .subjectId(identityVerification.getProcessId())
                .build();
        audit.info(message, auditDetail, args);
    }

    /**
     * Audit response from the provider for document verification at info level.
     *
     * @param ownerId Owner identification.
     * @param identityVerification Identity verification.
     * @param documentResponseJson Sanitized document verification provider response JSON (without personal data)
     * @param message message, arguments may be put to via template {@code {}}
     * @param args message arguments
     */
    public void auditDocumentVerificationProvider(final OwnerId ownerId, IdentityVerificationEntity identityVerification, final JsonNode documentResponseJson, final String message, final Object... args) {
        final AuditDetail auditDetail = AuditDetail.builder()
                .type(AuditType.DOCUMENT_VERIFICATION_PROVIDER.code)
                .subjectId(identityVerification.getId())
                .param(ACTIVATION_ID, ownerId.getActivationId())
                .param(USER_ID, ownerId.getUserId())
                .param(DOCUMENT_RESPONSE_JSON, documentResponseJson)
                .build();

        audit.info(message, auditDetail, args);
    }

    private static AuditDetail createAuditDetail(final OnboardingOtpEntity otp, final IdentityVerificationEntity identityVerification) {
        return AuditDetail.builder()
                .type(AuditType.OTP.code)
                .subjectId(otp.getId())
                .param(IDENTITY_VERIFICATION_ID, identityVerification.getId())
                .param(PROCESS_ID, identityVerification.getProcessId())
                .param(ACTIVATION_ID, identityVerification.getActivationId())
                .param(USER_ID, identityVerification.getUserId())
                .param(OTP_ID, otp.getId())
                .build();
    }

    private static AuditDetail createAuditDetail(final OnboardingOtpEntity otp) {
        final OnboardingProcessEntity process = otp.getProcess();
        return AuditDetail.builder()
                .type(AuditType.OTP.code)
                .subjectId(otp.getId())
                .param(ACTIVATION_ID, process.getActivationId())
                .param(PROCESS_ID, process.getId())
                .param(USER_ID, process.getUserId())
                .param(OTP_ID, otp.getId())
                .build();
    }

    private static AuditDetail.Builder createAuditDetailBuilder(final AuditType type, final IdentityVerificationEntity identityVerification) {
        return AuditDetail.builder()
                .type(type.code)
                .param(IDENTITY_VERIFICATION_ID, identityVerification.getId())
                .param(PROCESS_ID, identityVerification.getProcessId())
                .param(ACTIVATION_ID, identityVerification.getActivationId())
                .param(USER_ID, identityVerification.getUserId());
    }

    private static AuditDetail createAuditDetail(final DocumentVerificationEntity document) {
        final IdentityVerificationEntity identityVerification = document.getIdentityVerification();
        return AuditDetail.builder()
                .type(AuditType.DOCUMENT_VERIFICATION.code)
                .subjectId(document.getVerificationId())
                .param(IDENTITY_VERIFICATION_ID, identityVerification.getId())
                .param(PROCESS_ID, identityVerification.getProcessId())
                .param(ACTIVATION_ID, identityVerification.getActivationId())
                .param(USER_ID, identityVerification.getUserId())
                .param(DOCUMENT_ID, document.getId())
                .param(DOCUMENT_VERIFICATION_ID, document.getVerificationId())
                .build();
    }

    private static AuditDetail.Builder createAuditDetailBuilder(final AuditType type, final OnboardingProcessEntity process, final String identityVerificationId) {
        final AuditDetail.Builder builder = AuditDetail.builder()
                .type(type.code)
                .param(PROCESS_ID, process.getId());

        if (identityVerificationId != null) {
            builder.param(IDENTITY_VERIFICATION_ID, identityVerificationId);
        }

        final String activationId = process.getActivationId();
        if (activationId != null) {
            builder.param(ACTIVATION_ID, activationId);
        }

        final String targetActivationId = process.getTargetActivationId();
        if (targetActivationId != null) {
            builder.param(TARGET_ACTIVATION_ID, targetActivationId);
        }

        final String userId = process.getUserId();
        if (userId != null) {
            builder.param(USER_ID, userId);
        }

        return builder;
    }

    private enum AuditType {
        PROCESS("process"),
        OTP("otp"),
        IDENTITY_VERIFICATION("identityVerification"),
        ACTIVATION("activation"),
        DOCUMENT_VERIFICATION("documentVerification"),
        PRESENCE_CHECK_PROVIDER("presenceCheckProvider"),
        DOCUMENT_VERIFICATION_PROVIDER("documentVerificationProvider"),
        ONBOARDING_PROVIDER("onboardingProvider");

        private final String code;

        AuditType(final String code) {
            this.code = code;
        }
    }
}
