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

import com.wultra.core.rest.client.base.RestClientConfiguration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/**
 * Configuration properties for ReadID document verification provider. No {@code @Data}, its {@code toString} would print the keys.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ConfigurationProperties(prefix = "enrollment-server-onboarding.document-verification.readid")
@Validated
@Getter
@Setter
@Slf4j
public class ReadIdConfigProperties {

    /**
     * REST client configuration, {@code baseUrl} is the ReadID host.
     */
    @NotNull
    @Valid
    private RestClientConfiguration restClientConfig = defaultRestClientConfig();

    /**
     * Access key of the ReadID server application.
     */
    @NotBlank
    private String serverAccessKey;

    /**
     * Access key of the ReadID SDK application.
     */
    @NotBlank
    private String sdkAccessKey;

    /**
     * Base URL returned to the mobile SDK, derived from {@code restClientConfig.baseUrl} when blank.
     */
    private String sdkBaseUrl;

    /**
     * Maximum age of a ReadID session at verification, at most 24 hours.
     */
    @NotNull
    @DurationMin(nanos = 1, message = "maxSessionAge must be positive")
    @DurationMax(hours = 24, message = "maxSessionAge must be at most 24 hours")
    private Duration maxSessionAge = Duration.ofMinutes(30);

    /**
     * How long the document submit waits for ReadID to finish a busy session, at most 1 minute.
     * The request thread and its database transaction are held for that time.
     */
    @NotNull
    @DurationMin(nanos = 1, message = "sessionFinishTimeout must be positive")
    @DurationMax(minutes = 1, message = "sessionFinishTimeout must be at most 1 minute")
    private Duration sessionFinishTimeout = Duration.ofSeconds(15);

    /**
     * Whether names and date of birth extracted from all documents of the process must match.
     */
    private boolean extractedDataCheckEnabled = true;

    /**
     * Denied issuing countries (ISO 3166-1 alpha-3 or ICAO codes), the specimen country {@code UTO} by default.
     */
    private Set<String> deniedIssuingCountries = Set.of("UTO");

    /**
     * Whether EAC chip authentication is accepted for documents without active authentication.
     */
    private boolean acceptChipAuthenticationOnly;

    /**
     * Additional document code prefixes ({@code A}, {@code C}) accepted as ID cards.
     */
    private Set<String> additionalIdCardCodes = Set.of();

    /**
     * Whether the ReadID session is deleted after the submit transaction commits, except failed and foreign sessions.
     */
    private boolean deleteSessionEnabled = true;

    /**
     * Startup check: the server and SDK access keys differ.
     *
     * @return {@code true} if valid.
     */
    @AssertTrue(message = "serverAccessKey and sdkAccessKey must differ")
    public boolean isKeysDistinct() {
        return serverAccessKey == null || !serverAccessKey.equals(sdkAccessKey);
    }

    /**
     * Startup check: the ReadID base URL uses https.
     *
     * @return {@code true} if valid.
     */
    @AssertTrue(message = "restClientConfig.baseUrl must be set and use https")
    public boolean isBaseUrlHttps() {
        return restClientConfig == null || isHttps(restClientConfig.getBaseUrl());
    }

    /**
     * Startup check: the SDK base URL is blank or uses https.
     *
     * @return {@code true} if valid.
     */
    @AssertTrue(message = "sdkBaseUrl must use https")
    public boolean isSdkBaseUrlHttps() {
        return !StringUtils.hasText(sdkBaseUrl) || isHttps(sdkBaseUrl);
    }

    /**
     * Startup check: the REST client neither accepts invalid TLS certificates nor follows redirects.
     *
     * @return {@code true} if valid.
     */
    @AssertTrue(message = "restClientConfig.acceptInvalidSslCertificate and restClientConfig.followRedirectEnabled must be false")
    public boolean isRestClientSecure() {
        return restClientConfig == null || !(restClientConfig.isAcceptInvalidSslCertificate() || restClientConfig.isFollowRedirectEnabled());
    }

    /**
     * Startup check: every denied issuing country is a known country code, so that a typo or an alpha-2 code
     * does not silently leave the country allowed.
     *
     * @return {@code true} if valid.
     */
    @AssertTrue(message = "deniedIssuingCountries must contain only ISO 3166-1 alpha-3 or ICAO country codes")
    public boolean isDeniedIssuingCountriesValid() {
        return deniedIssuingCountries == null || deniedIssuingCountries.stream().map(ReadIdCountryCodes::normalize).allMatch(Objects::nonNull);
    }

    private static boolean isHttps(final String url) {
        if (url == null) {
            return false;
        }
        try {
            final URI uri = new URI(url.trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && StringUtils.hasText(uri.getHost());
        } catch (URISyntaxException e) {
            logger.debug("Invalid URL: {}", url, e);
            return false;
        }
    }

    private static RestClientConfiguration defaultRestClientConfig() {
        final RestClientConfiguration config = new RestClientConfiguration();
        config.setMaxInMemorySize(10 * 1024 * 1024);
        return config;
    }
}
