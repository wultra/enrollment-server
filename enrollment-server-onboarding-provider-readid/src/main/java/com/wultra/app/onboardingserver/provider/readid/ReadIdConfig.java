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
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
class ReadIdConfig {

    private static final String SDK_BASE_PATH = "/odata/v1/ODataServlet/";

    @Bean("readIdRestClient")
    RestClient readIdRestClient(final ReadIdConfigProperties properties) throws RestClientException {
        logger.info("Registering ReadID RestClient with base URL: {}", properties.getRestClientConfig().getBaseUrl());

        final HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);

        final var restClientConfig = properties.getRestClientConfig();
        restClientConfig.setDefaultHttpHeaders(httpHeaders);

        return new DefaultRestClient(restClientConfig);
    }

    @Bean("readIdClock")
    Clock readIdClock() {
        return Clock.systemUTC();
    }

    @Bean("readIdServerTokenProvider")
    ReadIdTokenProvider readIdServerTokenProvider(
            @Qualifier("readIdRestClient") final RestClient restClient,
            final ReadIdConfigProperties properties,
            @Qualifier("readIdClock") final Clock clock) {

        return new ReadIdTokenProvider(restClient, properties.getServerAccessKey(), clock);
    }

    @Bean("readIdSdkTokenProvider")
    ReadIdTokenProvider readIdSdkTokenProvider(
            @Qualifier("readIdRestClient") final RestClient restClient,
            final ReadIdConfigProperties properties,
            @Qualifier("readIdClock") final Clock clock) {

        return new ReadIdTokenProvider(restClient, properties.getSdkAccessKey(), clock);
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
            final ReadIdConfigProperties properties,
            @Qualifier("readIdClock") final Clock clock) {

        return new ReadIdDocumentVerificationProvider(restApiService, sdkTokenProvider, resolveSdkBaseUrl(properties), clock);
    }

    static String resolveSdkBaseUrl(final ReadIdConfigProperties properties) {
        if (StringUtils.hasText(properties.getSdkBaseUrl())) {
            return properties.getSdkBaseUrl().trim();
        }
        final String baseUrl = properties.getRestClientConfig().getBaseUrl().trim();
        final String baseUrlWithoutSlash = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return baseUrlWithoutSlash + SDK_BASE_PATH;
    }
}
