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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test for {@link ReadIdConfigProperties} startup validation and SDK base URL resolution.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdConfigPropertiesTest {

    private static final String PREFIX = "enrollment-server-onboarding.document-verification.readid.";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void startsWithValidConfiguration() {
        contextRunner.withPropertyValues(toPropertyValues(validProperties()))
                .withPropertyValues(PREFIX + "sdkBaseUrl=https://sdk.readid.example/odata/v1/ODataServlet/")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(ReadIdConfigProperties.class));
    }

    @ParameterizedTest
    @MethodSource("invalidConfigurations")
    void failsToStartWithInvalidConfiguration(final String property, final String value, final String expectedField) {
        final Map<String, String> properties = validProperties();
        if (value == null) {
            properties.remove(property);
        } else {
            properties.put(property, value);
        }

        contextRunner.withPropertyValues(toPropertyValues(properties))
                .run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining(expectedField));
    }

    static Stream<Arguments> invalidConfigurations() {
        return Stream.of(
                Arguments.of("serverAccessKey", null, "serverAccessKey"),
                Arguments.of("sdkAccessKey", null, "sdkAccessKey"),
                Arguments.of("sdkAccessKey", " ", "sdkAccessKey"),
                Arguments.of("sdkAccessKey", "server-key", "keysDistinct"),
                Arguments.of("restClientConfig.baseUrl", null, "baseUrlHttps"),
                Arguments.of("restClientConfig.baseUrl", "http://readid.example", "baseUrlHttps"),
                Arguments.of("sdkBaseUrl", "http://sdk.readid.example/", "sdkBaseUrlHttps"),
                Arguments.of("restClientConfig.acceptInvalidSslCertificate", "true", "restClientSecure"),
                Arguments.of("restClientConfig.followRedirectEnabled", "true", "restClientSecure"),
                Arguments.of("additionalIdCardCodes", "AC,I", "additionalIdCardCodesValid"),
                Arguments.of("additionalIdCardCodes", "P", "additionalIdCardCodesValid"),
                Arguments.of("additionalIdCardCodes", "ACX", "additionalIdCardCodesValid"),
                Arguments.of("additionalIdCardCodes", "V", "additionalIdCardCodesValid"),
                Arguments.of("additionalIdCardCodes", "A<", "additionalIdCardCodesValid"),
                Arguments.of("additionalIdCardCodes", "C-", "additionalIdCardCodesValid"));
    }

    @Test
    void normalizesAdditionalIdCardCodesOnBinding() {
        contextRunner.withPropertyValues(toPropertyValues(validProperties()))
                .withPropertyValues(PREFIX + "additionalIdCardCodes= ac , ,C,ci,AC")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ReadIdConfigProperties.class).getAdditionalIdCardCodes())
                            .containsExactly("AC", "C", "CI");
                });
    }

    @Test
    void defaultsAdditionalIdCardCodesToEmpty() {
        contextRunner.withPropertyValues(toPropertyValues(validProperties()))
                .run(context -> assertThat(context.getBean(ReadIdConfigProperties.class).getAdditionalIdCardCodes()).isEmpty());
    }

    @Test
    void normalizesAdditionalIdCardCodesInSetter() {
        final ReadIdConfigProperties properties = new ReadIdConfigProperties();

        properties.setAdditionalIdCardCodes(Arrays.asList(" a ", null, "", "  ", "c2", "A"));
        assertThat(properties.getAdditionalIdCardCodes()).containsExactly("A", "C2");
        assertThat(properties.isAdditionalIdCardCodesValid()).isTrue();

        properties.setAdditionalIdCardCodes(null);
        assertThat(properties.getAdditionalIdCardCodes()).isEmpty();
        assertThat(properties.isAdditionalIdCardCodesValid()).isTrue();

        properties.setAdditionalIdCardCodes(List.of("ac", "p"));
        assertThat(properties.getAdditionalIdCardCodes()).containsExactly("AC", "P");
        assertThat(properties.isAdditionalIdCardCodesValid()).isFalse();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "https://readid.example,  null,                  https://readid.example/odata/v1/ODataServlet/",
            "https://readid.example/, '',                    https://readid.example/odata/v1/ODataServlet/",
            "https://readid.example,  ' https://sdk.example/ ', https://sdk.example/"
    })
    void resolvesSdkBaseUrl(final String baseUrl, final String sdkBaseUrl, final String expected) {
        final ReadIdConfigProperties properties = new ReadIdConfigProperties();
        properties.getRestClientConfig().setBaseUrl(baseUrl);
        properties.setSdkBaseUrl(sdkBaseUrl);

        assertThat(ReadIdConfig.resolveSdkBaseUrl(properties)).isEqualTo(expected);
    }

    private static Map<String, String> validProperties() {
        final Map<String, String> properties = new LinkedHashMap<>();
        properties.put("restClientConfig.baseUrl", "https://readid.example");
        properties.put("serverAccessKey", "server-key");
        properties.put("sdkAccessKey", "sdk-key");
        return properties;
    }

    private static String[] toPropertyValues(final Map<String, String> properties) {
        return properties.entrySet().stream()
                .map(it -> PREFIX + it.getKey() + "=" + it.getValue())
                .toArray(String[]::new);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ReadIdConfigProperties.class)
    static class PropertiesConfiguration {
    }
}
