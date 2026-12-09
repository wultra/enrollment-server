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
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.net.URISyntaxException;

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
