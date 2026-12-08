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

import com.wultra.app.onboardingserver.api.provider.DocumentVerificationProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Autowired
    @Qualifier("readIdSdkTokenProvider")
    private ReadIdTokenProvider sdkTokenProvider;

    @Test
    void registersReadIdProviderWithSeparateTokenProviders() {
        assertThat(documentVerificationProvider).isInstanceOf(ReadIdDocumentVerificationProvider.class);
        assertThat(serverTokenProvider).isNotSameAs(sdkTokenProvider);
    }
}
