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
package com.wultra.app.onboardingserver.controller.api;

import com.wultra.app.enrollmentserver.api.model.onboarding.request.ConfigurationRequest;
import com.wultra.app.enrollmentserver.api.model.onboarding.response.ConfigurationResponse;
import com.wultra.app.enrollmentserver.api.model.onboarding.response.ConfigurationResponse.DocumentScanningMethod;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.common.database.entity.OnboardingProcessConfigurationEntity;
import com.wultra.app.onboardingserver.common.database.entity.OnboardingProcessConfigurationValue;
import com.wultra.app.onboardingserver.configuration.OnboardingConfig;
import com.wultra.app.onboardingserver.impl.service.ConfigurationService;
import com.wultra.core.rest.model.base.request.ObjectRequest;
import com.wultra.security.powerauth.rest.api.spring.encryption.EncryptionContext;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Test for {@link ConfigurationController}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@ExtendWith(MockitoExtension.class)
class ConfigurationControllerTest {

    @Mock
    private ConfigurationService configurationService;

    @Mock
    private OnboardingConfig onboardingConfig;

    @Mock
    private DocumentVerificationProvider documentVerificationProvider;

    @InjectMocks
    private ConfigurationController tested;

    @ParameterizedTest
    @CsvSource({
            "true, PROVIDER_SESSION",
            "false, IMAGE_UPLOAD"
    })
    void testFetchConfiguration_documentScanningMethod(final boolean supportsProviderSession, final DocumentScanningMethod expected) throws Exception {
        final OnboardingProcessConfigurationEntity entity = mock(OnboardingProcessConfigurationEntity.class);
        when(entity.getConfiguration()).thenReturn(mock(OnboardingProcessConfigurationValue.class));
        when(configurationService.fetchConfiguration("default")).thenReturn(Optional.of(entity));
        when(onboardingConfig.getOtpResendPeriod()).thenReturn(Duration.ofSeconds(30));
        when(documentVerificationProvider.supportsProviderSession()).thenReturn(supportsProviderSession);

        final ConfigurationResponse result = tested.fetchConfiguration(
                new ObjectRequest<>(new ConfigurationRequest("default")), mock(EncryptionContext.class)).getResponseObject();

        assertEquals(expected, result.documentScanningMethod());
    }

}
