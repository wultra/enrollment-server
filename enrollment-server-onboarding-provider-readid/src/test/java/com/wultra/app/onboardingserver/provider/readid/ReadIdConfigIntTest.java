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

import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import com.wultra.app.onboardingserver.provider.readid.ReadIdRestApiService.SdkTokenCheck;
import com.wultra.app.onboardingserver.provider.readid.ReadIdRestApiService.SdkTokenRoleCheckResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Integration test of the ReadID provider wiring.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@SpringBootTest(classes = EnrollmentServerTestApplication.class)
@ActiveProfiles("test")
class ReadIdConfigIntTest {

    @Autowired
    private DocumentVerificationProvider documentVerificationProvider;

    @Autowired
    @Qualifier("readIdServerTokenProvider")
    private ReadIdTokenProvider serverTokenProvider;

    @MockitoBean(name = "readIdSdkTokenProvider")
    private ReadIdTokenProvider sdkTokenProvider;

    @MockitoBean
    private ReadIdRestApiService restApiService;

    @BeforeEach
    void setUp() throws Exception {
        when(restApiService.checkSdkTokenRole()).thenReturn(
                new SdkTokenCheck(SdkTokenRoleCheckResult.PASSED, new ReadIdToken("sdk-token", Duration.ofDays(7))));
    }

    @Test
    void registersReadIdProviderWithDerivedSdkBaseUrl() throws Exception {
        assertThat(documentVerificationProvider).isInstanceOf(ReadIdDocumentVerificationProvider.class);
        assertThat(serverTokenProvider).isNotSameAs(sdkTokenProvider);
        assertThat(initSdkBaseUrl(documentVerificationProvider)).isEqualTo("https://localhost/odata/v1/ODataServlet/");
    }

    @Nested
    @TestPropertySource(properties = "enrollment-server-onboarding.document-verification.readid.sdkBaseUrl=https://sdk.readid.example/")
    class ExplicitSdkBaseUrl {

        @Autowired
        private DocumentVerificationProvider provider;

        @Test
        void returnsConfiguredSdkBaseUrl() throws Exception {
            assertThat(initSdkBaseUrl(provider)).isEqualTo("https://sdk.readid.example/");
        }
    }

    private static String initSdkBaseUrl(final DocumentVerificationProvider provider) throws Exception {
        return provider.initVerificationSdk(new OwnerId(), Map.of("processId", "process-1")).getAttributes().get("readid-base-url");
    }
}
