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

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalization of ICAO 9303 country codes to ISO 3166-1 alpha-3.
 * Codes differing from ISO are mapped ({@code D}, British {@code GB*} variants, {@code RKS}, and the erroneous {@code BAH} and {@code ZIM}); other ICAO special codes (for example {@code EUE}, {@code UNO}, {@code XXA}) are kept unchanged. Any other code is unknown.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
public final class ReadIdCountryCodes {

    private static final Map<String, String> ICAO_TO_ISO = Map.of(
            "D", "DEU",
            "GBD", "GBR",
            "GBN", "GBR",
            "GBO", "GBR",
            "GBP", "GBR",
            "GBS", "GBR",
            "RKS", "XKX",
            "BAH", "BHS",
            "ZIM", "ZWE");

    private static final Set<String> ICAO_SPECIAL = Set.of("EUE", "UNO", "UNA", "UNK", "XKX", "XXA", "XXB", "XXC", "XXX", "UTO");

    private static final Set<String> KNOWN = knownCodes();

    private ReadIdCountryCodes() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Normalizes the country code: strips filler characters, upper-cases it and maps ICAO codes that differ from ISO.
     *
     * @param code ICAO 9303 country code, for example {@code D<<}
     * @return normalized code or {@code null} when the code is blank or not a recognized ISO 3166-1 alpha-3 or ICAO special code
     */
    public static String normalize(final String code) {
        if (code == null) {
            return null;
        }
        final String stripped = code.replace("<", "").trim().toUpperCase(Locale.ROOT);
        if (stripped.isEmpty()) {
            return null;
        }
        final String normalized = ICAO_TO_ISO.getOrDefault(stripped, stripped);
        return KNOWN.contains(normalized) ? normalized : null;
    }

    private static Set<String> knownCodes() {
        final Set<String> codes = new HashSet<>(Locale.getISOCountries(Locale.IsoCountryCode.PART1_ALPHA3));
        codes.addAll(ICAO_SPECIAL);
        return Set.copyOf(codes);
    }
}
