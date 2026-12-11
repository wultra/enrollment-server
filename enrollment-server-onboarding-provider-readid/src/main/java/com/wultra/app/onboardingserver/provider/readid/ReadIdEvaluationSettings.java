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

import lombok.Builder;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Settings of the ReadID session evaluation.
 *
 * @param maxSessionAge maximum age of the session, {@code null} disables the age check
 * @param deniedIssuingCountries denied issuing countries (ISO 3166-1 alpha-3)
 * @param acceptChipAuthenticationOnly whether EAC chip authentication may replace active authentication
 * @param additionalIdCardCodes additional document code prefixes (for example {@code A}) accepted as ID cards
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Builder
public record ReadIdEvaluationSettings(
        Duration maxSessionAge,
        Set<String> deniedIssuingCountries,
        boolean acceptChipAuthenticationOnly,
        Set<String> additionalIdCardCodes) {

    /**
     * Normalizes sets to immutable sets (country codes like ICAO codes in documents), ignoring {@code null} elements; {@code null} means empty.
     */
    public ReadIdEvaluationSettings {
        deniedIssuingCountries = normalized(deniedIssuingCountries, ReadIdCountryCodes::normalize);
        additionalIdCardCodes = normalized(additionalIdCardCodes, value -> value.trim().toUpperCase(Locale.ROOT));
    }

    private static Set<String> normalized(final Set<String> values, final UnaryOperator<String> normalizer) {
        return values == null ? Set.of() : values.stream()
                .filter(Objects::nonNull)
                .map(normalizer)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
    }
}
