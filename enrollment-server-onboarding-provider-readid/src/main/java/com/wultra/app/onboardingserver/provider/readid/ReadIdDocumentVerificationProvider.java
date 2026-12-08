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

import com.wultra.app.enrollmentserver.model.integration.*;
import com.wultra.app.onboardingserver.api.errorhandling.DocumentVerificationException;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.common.database.entity.DocumentResultEntity;
import com.wultra.app.onboardingserver.common.database.entity.DocumentVerificationEntity;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.wultra.app.onboardingserver.common.logging.StructuredLogging.*;

/**
 * Implementation of the {@link DocumentVerificationProvider} with <a href="https://www.signicat.com/">ReadID</a>
 * NFC document verification.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Slf4j
public class ReadIdDocumentVerificationProvider implements DocumentVerificationProvider {

    static final String ATTRIBUTE_ACCESS_TOKEN = "readid-access-token";
    static final String ATTRIBUTE_ACCESS_TOKEN_EXPIRES_IN = "readid-access-token-expires-in";
    static final String ATTRIBUTE_BASE_URL = "readid-base-url";
    static final String ATTRIBUTE_OPAQUE_ID = "readid-opaque-id";

    private static final Duration SDK_TOKEN_ROLE_CHECK_VALIDITY = Duration.ofHours(1);

    private final ReadIdRestApiService restApiService;
    private final ReadIdTokenProvider sdkTokenProvider;
    private final String sdkBaseUrl;
    private final Clock clock;

    private volatile Instant sdkTokenRoleCheckedAt;

    /**
     * Constructor.
     *
     * @param restApiService ReadID REST API service.
     * @param sdkTokenProvider Token provider of the ReadID SDK application.
     * @param sdkBaseUrl Base URL returned to the mobile SDK.
     * @param clock Clock.
     */
    ReadIdDocumentVerificationProvider(
            final ReadIdRestApiService restApiService,
            final ReadIdTokenProvider sdkTokenProvider,
            final String sdkBaseUrl,
            final Clock clock) {

        this.restApiService = restApiService;
        this.sdkTokenProvider = sdkTokenProvider;
        this.sdkBaseUrl = sdkBaseUrl;
        this.clock = clock;
    }

    /**
     * Whether the provider works with a provider session bound to the onboarding process.
     * <p>
     * See {@link ReadIdProviderSessionSupport} for the pending SPI change.
     *
     * @return Always {@code true}.
     */
    public boolean supportsProviderSession() {
        return true;
    }

    @Override
    public VerificationSdkInfo initVerificationSdk(final OwnerId ownerId, final Map<String, String> initAttributes)
            throws RemoteCommunicationException, DocumentVerificationException {

        final String processId = initAttributes == null ? null : initAttributes.get(ReadIdProviderSessionSupport.ATTRIBUTE_PROCESS_ID);
        logger.info("Init verification sdk initiated", action("initVerificationSdk"), stateInitiated(), kv("provider", "readid"), kv("ownerId", ownerId), kv("processId", processId));

        if (!StringUtils.hasText(processId)) {
            logger.warn("Init verification sdk failed, missing process ID", action("initVerificationSdk"), stateFailed(), kv("provider", "readid"), kv("ownerId", ownerId));
            throw new DocumentVerificationException("Missing process ID");
        }

        checkSdkTokenRole();

        final ReadIdToken token = sdkTokenProvider.newToken();
        final Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put(ATTRIBUTE_ACCESS_TOKEN, token.value());
        attributes.put(ATTRIBUTE_ACCESS_TOKEN_EXPIRES_IN, String.valueOf(token.expiresIn().toSeconds()));
        attributes.put(ATTRIBUTE_BASE_URL, sdkBaseUrl);
        attributes.put(ATTRIBUTE_OPAQUE_ID, processId);
        final VerificationSdkInfo sdkInfo = new VerificationSdkInfo(attributes);

        logger.info("Init verification sdk succeeded", action("initVerificationSdk"), stateSucceeded(), kv("provider", "readid"), kv("sdkInfo", sanitizeSdkInfo(sdkInfo)));
        return sdkInfo;
    }

    @Override
    public DocumentsSubmitResult checkDocumentUpload(final OwnerId id, final DocumentVerificationEntity document) {
        throw new UnsupportedOperationException("Method checkDocumentUpload is not supported by ReadID provider.");
    }

    @Override
    public DocumentsSubmitResult submitDocuments(final OwnerId id, final List<SubmittedDocument> documents) {
        throw new UnsupportedOperationException("Method submitDocuments is not supported by ReadID provider.");
    }

    @Override
    public boolean shouldStoreSelfie() {
        throw new UnsupportedOperationException("Method shouldStoreSelfie is not supported by ReadID provider.");
    }

    @Override
    public DocumentsVerificationResult verifyDocuments(final OwnerId id, final List<String> uploadIds) {
        throw new UnsupportedOperationException("Method verifyDocuments is not supported by ReadID provider.");
    }

    @Override
    public DocumentsVerificationResult getVerificationResult(final OwnerId id, final String verificationId) {
        throw new UnsupportedOperationException("Method getVerificationResult is not supported by ReadID provider.");
    }

    @Override
    public Image getPhoto(final String photoId) {
        throw new UnsupportedOperationException("Method getPhoto is not supported by ReadID provider.");
    }

    @Override
    public void cleanupDocuments(final OwnerId id, final List<String> uploadIds) {
        throw new UnsupportedOperationException("Method cleanupDocuments is not supported by ReadID provider.");
    }

    @Override
    public List<String> parseRejectionReasons(final DocumentResultEntity docResult) {
        throw new UnsupportedOperationException("Method parseRejectionReasons is not supported by ReadID provider.");
    }

    /**
     * Ensure that the SDK token cannot read or delete session data before it is handed out to the mobile app.
     */
    private void checkSdkTokenRole() throws RemoteCommunicationException, DocumentVerificationException {
        final Instant now = clock.instant();
        final Instant checkedAt = sdkTokenRoleCheckedAt;
        if (checkedAt != null && now.isBefore(checkedAt.plus(SDK_TOKEN_ROLE_CHECK_VALIDITY))) {
            return;
        }
        switch (restApiService.checkSdkTokenRole()) {
            case PASSED -> {
                // the SDK token has no reading and no managing role
            }
            case ROLE_DETECTED -> {
                logger.error("SDK token of the ReadID SDK application has a reading or managing role, check the ReadID application roles and access keys",
                        action("checkSdkTokenRole"), stateFailed(), kv("provider", "readid"));
                throw new DocumentVerificationException("ReadID SDK token role check failed");
            }
            case UNVERIFIED -> {
                logger.error("SDK token role of the ReadID SDK application could not be verified, ReadID did not answer as expected or is unavailable",
                        action("checkSdkTokenRole"), stateFailed(), kv("provider", "readid"));
                throw new DocumentVerificationException("ReadID SDK token role check failed");
            }
        }
        sdkTokenRoleCheckedAt = now;
    }

    private static String sanitizeSdkInfo(final VerificationSdkInfo sdkInfo) {
        final Map<String, String> attributes = new LinkedHashMap<>(sdkInfo.getAttributes());
        attributes.computeIfPresent(ATTRIBUTE_ACCESS_TOKEN, (key, value) -> "length:" + value.length());
        return new VerificationSdkInfo(attributes).toString();
    }
}
