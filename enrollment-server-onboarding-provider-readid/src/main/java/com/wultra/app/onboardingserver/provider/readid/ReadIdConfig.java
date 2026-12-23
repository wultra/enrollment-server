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

import com.wultra.app.onboardingserver.common.database.DocumentResultRepository;
import com.wultra.app.onboardingserver.common.database.DocumentVerificationRepository;
import com.wultra.app.onboardingserver.common.database.ProcessedDocumentDataRepository;
import com.wultra.core.rest.client.base.DefaultRestClient;
import com.wultra.core.rest.client.base.RestClient;
import com.wultra.core.rest.client.base.RestClientException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;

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

    private static final Duration BUSY_RETRY_INITIAL_DELAY = Duration.ofMillis(500);
    private static final Duration BUSY_RETRY_MAX_DELAY = Duration.ofSeconds(3);

    @Bean("readIdClock")
    Clock readIdClock() {
        return Clock.systemUTC();
    }

    @Bean("readIdRestClient")
    RestClient readIdRestClient(final ReadIdConfigProperties properties) throws RestClientException {
        logger.info("Registering ReadID RestClient with base URL: {}", properties.getRestClientConfig().getBaseUrl());

        final HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        properties.getRestClientConfig().setDefaultHttpHeaders(httpHeaders);
        properties.getRestClientConfig().setBaseUrl(properties.getRestClientConfig().getBaseUrl().trim());
        return new DefaultRestClient(properties.getRestClientConfig());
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
    ReadIdSessionEvaluator readIdSessionEvaluator(@Qualifier("readIdClock") final Clock clock) {
        return new ReadIdSessionEvaluator(clock);
    }

    @Bean
    ReadIdExtractedDataParser readIdExtractedDataParser(final ObjectMapper objectMapper) {
        return new ReadIdExtractedDataParser(objectMapper);
    }

    @Bean
    ReadIdDocumentVerificationProvider readIdDocumentVerificationProvider(
            @Qualifier("readIdSdkTokenProvider") final ReadIdTokenProvider sdkTokenProvider,
            final ReadIdConfigProperties properties,
            final ReadIdRestApiService restApiService,
            final ReadIdSessionEvaluator sessionEvaluator,
            final ReadIdExtractedDataParser extractedDataParser,
            final DocumentVerificationRepository documentVerificationRepository,
            final DocumentResultRepository documentResultRepository,
            final ProcessedDocumentDataRepository processedDocumentDataRepository,
            final ObjectMapper objectMapper,
            @Qualifier("readIdClock") final Clock clock) {
        return ReadIdDocumentVerificationProvider.builder()
                .sdkTokenProvider(sdkTokenProvider)
                .sdkBaseUrl(resolveSdkBaseUrl(properties))
                .restApiService(restApiService)
                .sessionEvaluator(sessionEvaluator)
                .extractedDataParser(extractedDataParser)
                .documentVerificationRepository(documentVerificationRepository)
                .documentResultRepository(documentResultRepository)
                .processedDocumentDataRepository(processedDocumentDataRepository)
                .objectMapper(objectMapper)
                .evaluationSettings(ReadIdEvaluationSettings.builder()
                        .maxSessionAge(properties.getMaxSessionAge())
                        .deniedIssuingCountries(properties.getDeniedIssuingCountries())
                        .acceptChipAuthenticationOnly(properties.isAcceptChipAuthenticationOnly())
                        .additionalIdCardCodes(properties.getAdditionalIdCardCodes())
                        .build())
                .extractedDataCheckEnabled(properties.isExtractedDataCheckEnabled())
                .deleteSessionEnabled(properties.isDeleteSessionEnabled())
                .busyRetryPolicy(RetryPolicy.builder()
                        .includes(ReadIdDocumentVerificationProvider.SessionBusyException.class)
                        // limited by the timeout only
                        .maxRetries(Long.MAX_VALUE)
                        .delay(BUSY_RETRY_INITIAL_DELAY)
                        .multiplier(2.0)
                        .maxDelay(BUSY_RETRY_MAX_DELAY)
                        .timeout(properties.getSessionFinishTimeout())
                        .build())
                .clock(clock)
                .build();
    }

    static String resolveSdkBaseUrl(final ReadIdConfigProperties properties) {
        if (StringUtils.hasText(properties.getSdkBaseUrl())) {
            return properties.getSdkBaseUrl().trim();
        }
        final String baseUrl = StringUtils.trimTrailingCharacter(properties.getRestClientConfig().getBaseUrl().trim(), '/');
        return baseUrl + "/odata/v1/ODataServlet/";
    }
}
