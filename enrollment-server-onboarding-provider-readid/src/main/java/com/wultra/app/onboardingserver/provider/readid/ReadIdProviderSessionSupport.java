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

/**
 * Provider session support constants not yet available in the document verification SPI.
 * <p>
 * Mirrors {@code DocumentVerificationProvider.ATTRIBUTE_PROCESS_ID} introduced together with
 * {@code DocumentVerificationProvider#supportsProviderSession()} (wultra/enrollment-server#2005).
 * Once that SPI change is available, use the SPI constant, annotate
 * {@link ReadIdDocumentVerificationProvider#supportsProviderSession()} with {@code @Override} and remove this class.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
final class ReadIdProviderSessionSupport {

    /**
     * Init attribute with the onboarding process ID, set by the server.
     */
    static final String ATTRIBUTE_PROCESS_ID = "processId";

    private ReadIdProviderSessionSupport() {
        throw new IllegalStateException("Utility class");
    }
}
