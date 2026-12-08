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
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Configuration properties for ReadID document verification provider.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@ConfigurationProperties(prefix = "enrollment-server-onboarding.document-verification.readid")
@Validated
@Getter
@Setter
public class ReadIdConfigProperties {

    private static final int DEFAULT_MAX_IN_MEMORY_SIZE = 10 * 1024 * 1024;

    private static final String HTTPS_PREFIX = "https://";

    /**
     * Additional ID card codes are ICAO 9303 document codes starting with {@code A} or {@code C}.
     */
    private static final Pattern ADDITIONAL_ID_CARD_CODE_PATTERN = Pattern.compile("^[AC][A-Z0-9]?$");

    /**
     * REST client configuration, {@code baseUrl} is the ReadID host.
     */
    @NotNull
    @Valid
    private RestClientConfiguration restClientConfig = defaultRestClientConfig();

    /**
     * Access key of the ReadID server application, used only to obtain the server access token.
     */
    @NotBlank
    private String serverAccessKey;

    /**
     * Access key of the ReadID SDK application, used only to obtain the SDK access token.
     */
    @NotBlank
    private String sdkAccessKey;

    /**
     * Base URL returned to the mobile SDK. Derived from {@code restClientConfig.baseUrl} when blank.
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
     * Check of extracted data from documents.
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
     * Additional document codes accepted as an ID card, upper case, each starting with {@code A} or {@code C}.
     */
    private List<String> additionalIdCardCodes = List.of();

    /**
     * Set denied issuing countries, normalized to upper case.
     *
     * @param deniedIssuingCountries Denied issuing countries.
     */
    public void setDeniedIssuingCountries(final Set<String> deniedIssuingCountries) {
        this.deniedIssuingCountries = deniedIssuingCountries == null ? Set.of() : deniedIssuingCountries.stream()
                .filter(StringUtils::hasText)
                .map(it -> it.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Set additional ID card codes, trimmed, normalized to upper case, blank values dropped.
     *
     * @param additionalIdCardCodes Additional ID card codes.
     */
    public void setAdditionalIdCardCodes(final List<String> additionalIdCardCodes) {
        this.additionalIdCardCodes = additionalIdCardCodes == null ? List.of() : additionalIdCardCodes.stream()
                .filter(StringUtils::hasText)
                .map(it -> it.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    /**
     * Check that each additional ID card code is a one or two character document code starting with {@code A} or {@code C}.
     *
     * @return {@code true} if all additional ID card codes are valid
     */
    @AssertTrue(message = "additionalIdCardCodes must contain only document codes starting with A or C, e.g. A, AC, C or CI")
    public boolean isAdditionalIdCardCodesValid() {
        return additionalIdCardCodes == null
                || additionalIdCardCodes.stream().allMatch(it -> ADDITIONAL_ID_CARD_CODE_PATTERN.matcher(it).matches());
    }

    /**
     * Check that the server and SDK access keys differ.
     *
     * @return {@code true} if the keys differ or one of them is missing
     */
    @AssertTrue(message = "serverAccessKey and sdkAccessKey must differ")
    public boolean isKeysDistinct() {
        return serverAccessKey == null || sdkAccessKey == null || !Objects.equals(serverAccessKey, sdkAccessKey);
    }

    /**
     * Check that the ReadID base URL is set and uses https.
     *
     * @return {@code true} if the base URL uses https
     */
    @AssertTrue(message = "restClientConfig.baseUrl must be set and use https")
    public boolean isBaseUrlHttps() {
        return restClientConfig == null || isHttps(restClientConfig.getBaseUrl());
    }

    /**
     * Check that the SDK base URL is blank or uses https.
     *
     * @return {@code true} if the SDK base URL is blank or uses https
     */
    @AssertTrue(message = "sdkBaseUrl must use https")
    public boolean isSdkBaseUrlHttps() {
        return !StringUtils.hasText(sdkBaseUrl) || isHttps(sdkBaseUrl);
    }

    /**
     * Check that the REST client neither accepts invalid TLS certificates nor follows redirects.
     *
     * @return {@code true} if the REST client configuration is secure
     */
    @AssertTrue(message = "restClientConfig.acceptInvalidSslCertificate and restClientConfig.followRedirectEnabled must be false")
    public boolean isRestClientSecure() {
        return restClientConfig == null
                || (!restClientConfig.isAcceptInvalidSslCertificate() && !restClientConfig.isFollowRedirectEnabled());
    }

    private static boolean isHttps(final String url) {
        return url != null && url.trim().toLowerCase(Locale.ROOT).startsWith(HTTPS_PREFIX);
    }

    private static RestClientConfiguration defaultRestClientConfig() {
        final RestClientConfiguration config = new RestClientConfiguration();
        config.setMaxInMemorySize(DEFAULT_MAX_IN_MEMORY_SIZE);
        return config;
    }
}
