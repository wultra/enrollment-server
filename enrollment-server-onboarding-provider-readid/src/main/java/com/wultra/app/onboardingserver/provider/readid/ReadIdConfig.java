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

import com.wultra.core.rest.client.base.DefaultRestClient;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;

import java.time.Clock;

/**
 * Configuration for ReadID specific beans.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ConditionalOnProperty(value = "enrollment-server-onboarding.document-verification.provider", havingValue = "readid")
@EnableConfigurationProperties(ReadIdConfigProperties.class)
@Configuration
class ReadIdConfig {

    @Bean("readIdRestClient")
    RestClient readIdRestClient(final ReadIdConfigProperties properties) throws RestClientException {
        final HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        properties.getRestClientConfig().setDefaultHttpHeaders(httpHeaders);
        properties.getRestClientConfig().setBaseUrl(properties.getRestClientConfig().getBaseUrl().trim());
        return new DefaultRestClient(properties.getRestClientConfig());
    }

    @Bean("readIdServerTokenProvider")
    ReadIdTokenProvider readIdServerTokenProvider(@Qualifier("readIdRestClient") final RestClient restClient, final ReadIdConfigProperties properties) {
        return new ReadIdTokenProvider(restClient, properties.getServerAccessKey(), Clock.systemUTC());
    }

    @Bean("readIdSdkTokenProvider")
    ReadIdTokenProvider readIdSdkTokenProvider(@Qualifier("readIdRestClient") final RestClient restClient, final ReadIdConfigProperties properties) {
        return new ReadIdTokenProvider(restClient, properties.getSdkAccessKey(), Clock.systemUTC());
    }

    @Bean
    ReadIdRestApiService readIdRestApiService(
            @Qualifier("readIdRestClient") final RestClient restClient,
            @Qualifier("readIdServerTokenProvider") final ReadIdTokenProvider serverTokenProvider,
            @Qualifier("readIdSdkTokenProvider") final ReadIdTokenProvider sdkTokenProvider) {
        return new ReadIdRestApiService(restClient, serverTokenProvider, sdkTokenProvider);
    }

    @Bean
    public ReadIdDocumentVerificationProvider readIdDocumentVerificationProvider(
            final ReadIdRestApiService restApiService,
            @Qualifier("readIdSdkTokenProvider") final ReadIdTokenProvider sdkTokenProvider,
            final ReadIdConfigProperties properties) {
        return new ReadIdDocumentVerificationProvider(restApiService, sdkTokenProvider, resolveSdkBaseUrl(properties), Clock.systemUTC());
    }

    static String resolveSdkBaseUrl(final ReadIdConfigProperties properties) {
        if (StringUtils.hasText(properties.getSdkBaseUrl())) {
            return properties.getSdkBaseUrl().trim();
        }
        return properties.getRestClientConfig().getBaseUrl().trim().replaceAll("/+$", "") + "/odata/v1/ODataServlet/";
    }
}
