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
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Configuration properties for ReadID document verification provider. No {@code @Data}, its {@code toString} would print the keys.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ConfigurationProperties(prefix = "enrollment-server-onboarding.document-verification.readid")
@Validated
@Getter
@Setter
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
     * Whether ReadID sessions are deleted after processing.
     */
    private boolean deleteSessionEnabled = true;

    /**
     * Maximum age of a ReadID session accepted for verification.
     */
    private Duration maxSessionAge = Duration.ofMinutes(30);

    /**
     * Whether extracted data are cross-checked.
     */
    private boolean extractedDataCheckEnabled = true;

    /**
     * Issuing countries never accepted, upper case.
     */
    private Set<String> deniedIssuingCountries = Set.of("UTO");

    /**
     * Whether chip authentication without active authentication is accepted.
     */
    private boolean acceptChipAuthenticationOnly;

    /**
     * Additional document codes accepted as an ID card.
     */
    private List<String> additionalIdCardCodes = List.of();

    /**
     * Set denied issuing countries, normalized to upper case.
     *
     * @param deniedIssuingCountries Denied issuing countries.
     */
    public void setDeniedIssuingCountries(final Set<String> deniedIssuingCountries) {
        this.deniedIssuingCountries = deniedIssuingCountries.stream()
                .filter(StringUtils::hasText)
                .map(it -> it.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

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

    private static boolean isHttps(final String url) {
        return url != null && url.trim().toLowerCase(Locale.ROOT).startsWith("https://");
    }

    private static RestClientConfiguration defaultRestClientConfig() {
        final RestClientConfiguration config = new RestClientConfiguration();
        config.setMaxInMemorySize(10 * 1024 * 1024);
        return config;
    }
}
