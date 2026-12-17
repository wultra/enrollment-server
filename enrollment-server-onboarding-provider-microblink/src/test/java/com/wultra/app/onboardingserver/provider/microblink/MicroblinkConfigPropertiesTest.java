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
package com.wultra.app.onboardingserver.provider.microblink;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Test of {@link MicroblinkConfigProperties} binding.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
class MicroblinkConfigPropertiesTest {

    private static final String PREFIX = "enrollment-server-onboarding.document-verification.microblink";

    @Test
    void testDefaultHeaders_properties() {
        final var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                PREFIX + ".default-headers[0].name", "Microblink-Verify-Version",
                PREFIX + ".default-headers[0].value", "4000.5")));

        final var result = Binder.get(environment).bind(PREFIX, MicroblinkConfigProperties.class).get();

        assertEquals(1, result.getDefaultHeaders().size());
        assertEquals("Microblink-Verify-Version", result.getDefaultHeaders().get(0).name());
        assertEquals("4000.5", result.getDefaultHeaders().get(0).value());
    }

    @Test
    void testDefaultHeaders_environmentVariablesWithUnderscores() {
        // Azure App Service allows only letters, numbers, periods and underscores in setting names
        final var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                "ENROLLMENT_SERVER_ONBOARDING_DOCUMENT_VERIFICATION_MICROBLINK_DEFAULT_HEADERS_0_NAME", "Microblink-Verify-Version",
                "ENROLLMENT_SERVER_ONBOARDING_DOCUMENT_VERIFICATION_MICROBLINK_DEFAULT_HEADERS_0_VALUE", "4000.5")));

        final var result = Binder.get(environment).bind(PREFIX, MicroblinkConfigProperties.class).get();

        assertEquals(1, result.getDefaultHeaders().size());
        assertEquals("Microblink-Verify-Version", result.getDefaultHeaders().get(0).name());
        assertEquals("4000.5", result.getDefaultHeaders().get(0).value());
    }

    @Test
    void testDefaultHeaders_environmentVariablesWithoutHyphens() {
        final var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                "ENROLLMENTSERVERONBOARDING_DOCUMENTVERIFICATION_MICROBLINK_DEFAULTHEADERS_0_NAME", "Microblink-Verify-Version",
                "ENROLLMENTSERVERONBOARDING_DOCUMENTVERIFICATION_MICROBLINK_DEFAULTHEADERS_0_VALUE", "4000.5")));

        final var result = Binder.get(environment).bind(PREFIX, MicroblinkConfigProperties.class).get();

        assertEquals(1, result.getDefaultHeaders().size());
        assertEquals("Microblink-Verify-Version", result.getDefaultHeaders().get(0).name());
        assertEquals("4000.5", result.getDefaultHeaders().get(0).value());
    }

}
