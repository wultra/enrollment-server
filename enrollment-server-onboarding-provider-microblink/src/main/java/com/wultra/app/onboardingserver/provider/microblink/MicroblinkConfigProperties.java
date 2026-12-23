/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2025 Wultra s.r.o.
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
package com.wultra.app.onboardingserver.provider.microblink;

import com.wultra.app.onboardingserver.provider.microblink.model.api.DocumentVerificationProcessingOptions;
import com.wultra.app.onboardingserver.provider.microblink.model.api.DocumentVerificationUseCaseOptions;
import com.wultra.core.rest.client.base.RestClientConfiguration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuration properties for Microblink document verification provider.
 *
 * @author Michal Rozehnal, michal.rozehnal@wultra.com
 */
@ConfigurationProperties(prefix = "enrollment-server-onboarding.document-verification.microblink")
@Validated
@Getter
@Setter
public class MicroblinkConfigProperties {

    /**
     * REST client configuration
     */
    private RestClientConfiguration restClientConfig;

    /**
     * Custom HTTP headers sent with every request to Microblink, for example {@code Microblink-Verify-Version}.
     * The header name is a value, not a part of the property name, so it can be set via environment variables.
     */
    @Valid
    private List<DefaultHeader> defaultHeaders = List.of();

    /**
     * Check of extracted data from documents.
     */
    private boolean extractedDataCheckEnabled;

    /**
     * Configurations for mobile SDK.
     */
    @Valid
    private List<SdkConfig> mobileSdkConfigs = new ArrayList<>();

    /**
     * The {@code options} field used in REST API request body.
     */
    private DocumentVerificationProcessingOptions requestOptions;

    /**
     * The {@code useCase} field used in REST API request body.
     */
    private DocumentVerificationUseCaseOptions requestUseCase;

    /**
     * Optional list of 2nd level check names (from the response {@code checks} tree) that must all have
     * {@code result=Pass} for the document to be considered accepted, in addition to
     * {@code verification.recommendedOutcome=Accept}. Empty by default, i.e. only {@code recommendedOutcome}
     * is evaluated.
     */
    private List<String> requiredChecks = new ArrayList<>();

    /**
     * Custom HTTP header.
     *
     * @param name header name
     * @param value header value
     */
    public record DefaultHeader(
            @NotBlank String name,
            @NotBlank String value
    ) {}

    /**
     * Microblink mobile SDK configuration.
     *
     * @param origin Bundle ID / App ID
     * @param platform mobile platform
     * @param licenseKey license key for mobile SDK
     */
    public record SdkConfig(
            @NotBlank String origin,
            @NotBlank String platform,
            @NotBlank String licenseKey
    ) {}
}
