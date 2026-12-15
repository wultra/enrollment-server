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

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compares names of one person read from different documents, as printed (DG11, with diacritics) or from the MRZ
 * (transliterated, possibly truncated).
 * <p>
 * Values are upper-cased, transliterated by ICAO 9303 or stripped of diacritics, and non-letters are removed. Both
 * values must be non-empty. They match when equal, or when the shorter value is a prefix of the other and comes from a
 * truncated MRZ name. The extracted data does not carry the name origin, so a name counts as a truncated MRZ name when
 * it contains only letters {@code A-Z} and spaces and the MRZ name field encoded from it
 * ({@code SURNAME<<GIVEN<NAMES}) has exactly the full length of the TD1, TD2 or TD3 name field.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
final class ReadIdNameMatcher {

    private static final Set<Integer> MRZ_NAME_FIELD_LENGTHS = Set.of(30, 31, 39);
    private static final Pattern MRZ_NAME = Pattern.compile("[A-Z ]+");
    private static final Pattern NON_LETTERS = Pattern.compile("[^A-Z]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final Map<String, String> ICAO_TRANSLITERATION = Map.ofEntries(
            Map.entry("Ä", "AE"),
            Map.entry("Ö", "OE"),
            Map.entry("Ü", "UE"),
            Map.entry("Å", "AA"),
            Map.entry("Æ", "AE"),
            Map.entry("Ø", "OE"),
            Map.entry("Œ", "OE"),
            Map.entry("Þ", "TH"),
            Map.entry("Ĳ", "IJ"));

    private ReadIdNameMatcher() {
    }

    /**
     * Whether two names match.
     *
     * @param first first name value
     * @param firstTruncated whether the first value comes from a truncated MRZ name
     * @param second second name value
     * @param secondTruncated whether the second value comes from a truncated MRZ name
     * @return {@code true} if the names match
     */
    static boolean matches(final String first, final boolean firstTruncated, final String second, final boolean secondTruncated) {
        for (final String a : variants(first)) {
            for (final String b : variants(second)) {
                if (a.equals(b) || isTruncationOf(a, firstTruncated, b) || isTruncationOf(b, secondTruncated, a)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isTruncationOf(final String truncated, final boolean mayBeTruncated, final String full) {
        return mayBeTruncated && truncated.length() < full.length() && full.startsWith(truncated);
    }

    /**
     * Whether the name fills the whole MRZ name field, i.e. it may be truncated.
     *
     * @param surname surname
     * @param givenNames given names, may be {@code null}
     * @return {@code true} if the name looks like a truncated MRZ name
     */
    static boolean isTruncatedMrzName(final String surname, final String givenNames) {
        if (surname == null || !MRZ_NAME.matcher(surname).matches()
                || (givenNames != null && !MRZ_NAME.matcher(givenNames).matches())) {
            return false;
        }
        final int length = surname.length() + (givenNames == null ? 0 : 2 + givenNames.length());
        return MRZ_NAME_FIELD_LENGTHS.contains(length);
    }

    /**
     * Whether the name is empty, i.e. it contains no letters.
     *
     * @param value name value, may be {@code null}
     * @return {@code true} if the name is empty
     */
    static boolean isEmpty(final String value) {
        return variants(value).isEmpty();
    }

    private static List<String> variants(final String value) {
        if (value == null) {
            return List.of();
        }
        final String upper = Normalizer.normalize(value, Normalizer.Form.NFC).toUpperCase(Locale.ROOT);
        String transliterated = upper;
        for (final Map.Entry<String, String> entry : ICAO_TRANSLITERATION.entrySet()) {
            transliterated = transliterated.replace(entry.getKey(), entry.getValue());
        }
        return Stream.of(lettersOnly(transliterated), lettersOnly(upper))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private static String lettersOnly(final String value) {
        final String withoutDiacritics = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("");
        final String letters = NON_LETTERS.matcher(withoutDiacritics).replaceAll("");
        return letters.isEmpty() ? null : letters;
    }
}
