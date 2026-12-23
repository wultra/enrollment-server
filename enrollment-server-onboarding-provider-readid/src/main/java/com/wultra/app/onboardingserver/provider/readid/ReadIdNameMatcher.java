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

import com.ibm.icu.text.Transliterator;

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
 * Values are upper-cased, transliterated by ICAO 9303 (Latin, Cyrillic, Greek) with ICU4J as an additional fallback for any other script or stripped of diacritics, and non-letters are removed (letters of
 * scripts ICU cannot transliterate, such as CJK, are kept). Both
 * values must be non-empty. They match when equal, or when the shorter value is a prefix of the other and comes from a
 * truncated MRZ name. A name taken from the MRZ counts as a truncated MRZ name when
 * it contains only letters {@code A-Z} and spaces and the MRZ name field encoded from it
 * ({@code SURNAME<<GIVEN<NAMES}) has exactly the full length of the TD1, TD2 or TD3 name field.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
final class ReadIdNameMatcher {

    private static final Set<Integer> MRZ_NAME_FIELD_LENGTHS = Set.of(30, 31, 39);
    private static final Pattern MRZ_NAME = Pattern.compile("[A-Z ]+");
    private static final Pattern NON_LETTERS = Pattern.compile("[^\\p{L}]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final Map<String, String> ICAO_DIGRAPHS = Map.ofEntries(
            Map.entry("Ä", "AE"),
            Map.entry("Ö", "OE"),
            Map.entry("Ü", "UE"),
            Map.entry("Å", "AA"),
            Map.entry("Æ", "AE"),
            Map.entry("Ø", "OE"),
            Map.entry("Œ", "OE"),
            Map.entry("Þ", "TH"),
            Map.entry("Ĳ", "IJ"));
    // ICAO 9303 transliteration, which differs from ICU in some letters; ICU is only the fallback for other scripts.
    // Applied after diacritics are stripped, so only base letters (e.g. Й is already И) are needed here.
    private static final Map<String, String> ICAO_SCRIPTS = Map.ofEntries(
            // Latin letters without a canonical decomposition
            Map.entry("Ł", "L"), Map.entry("Ŀ", "L"), Map.entry("Đ", "D"), Map.entry("Ð", "D"),
            Map.entry("Ħ", "H"), Map.entry("Ŧ", "T"), Map.entry("Ŋ", "N"),
            // Cyrillic (Russian, Ukrainian, Belarusian, Bulgarian, Serbian, Macedonian)
            Map.entry("А", "A"), Map.entry("Б", "B"), Map.entry("В", "V"), Map.entry("Г", "G"),
            Map.entry("Ґ", "G"), Map.entry("Д", "D"), Map.entry("Ђ", "D"), Map.entry("Е", "E"),
            Map.entry("Є", "IE"), Map.entry("Ж", "ZH"), Map.entry("З", "Z"), Map.entry("Ѕ", "DZ"),
            Map.entry("И", "I"), Map.entry("І", "I"), Map.entry("Ј", "J"), Map.entry("К", "K"),
            Map.entry("Л", "L"), Map.entry("Љ", "LJ"), Map.entry("М", "M"), Map.entry("Н", "N"),
            Map.entry("Њ", "NJ"), Map.entry("О", "O"), Map.entry("П", "P"), Map.entry("Р", "R"),
            Map.entry("С", "S"), Map.entry("Т", "T"), Map.entry("Ћ", "C"), Map.entry("У", "U"),
            Map.entry("Ф", "F"), Map.entry("Х", "KH"), Map.entry("Ц", "TS"), Map.entry("Ч", "CH"),
            Map.entry("Џ", "DZ"), Map.entry("Ш", "SH"), Map.entry("Щ", "SHCH"), Map.entry("Ъ", "IE"),
            Map.entry("Ы", "Y"), Map.entry("Ь", ""), Map.entry("Э", "E"), Map.entry("Ю", "IU"),
            Map.entry("Я", "IA"),
            // Greek
            Map.entry("Α", "A"), Map.entry("Β", "V"), Map.entry("Γ", "G"), Map.entry("Δ", "D"),
            Map.entry("Ε", "E"), Map.entry("Ζ", "Z"), Map.entry("Η", "I"), Map.entry("Θ", "TH"),
            Map.entry("Ι", "I"), Map.entry("Κ", "K"), Map.entry("Λ", "L"), Map.entry("Μ", "M"),
            Map.entry("Ν", "N"), Map.entry("Ξ", "X"), Map.entry("Ο", "O"), Map.entry("Π", "P"),
            Map.entry("Ρ", "R"), Map.entry("Σ", "S"), Map.entry("Τ", "T"), Map.entry("Υ", "Y"),
            Map.entry("Φ", "F"), Map.entry("Χ", "CH"), Map.entry("Ψ", "PS"), Map.entry("Ω", "O"));
    // Bulgarian passports transliterate Ъ as A
    private static final Map<String, String> BULGARIAN_OVERRIDE = Map.of("Ъ", "A");
    // ICU Transliterator instances are not thread-safe
    private static final ThreadLocal<Transliterator> TO_ASCII = ThreadLocal.withInitial(
            () -> Transliterator.getInstance("Any-Latin; Latin-ASCII"));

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
        String digraphs = upper;
        for (final Map.Entry<String, String> entry : ICAO_DIGRAPHS.entrySet()) {
            digraphs = digraphs.replace(entry.getKey(), entry.getValue());
        }
        return Stream.of(
                        lettersOnly(digraphs, Map.of()),
                        lettersOnly(upper, Map.of()),
                        lettersOnly(upper, BULGARIAN_OVERRIDE),
                        lettersOnly(icuTransliterate(upper), Map.of()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private static String icuTransliterate(final String value) {
        return TO_ASCII.get().transliterate(value);
    }

    private static String lettersOnly(final String value, final Map<String, String> overrides) {
        final String text = Normalizer.normalize(
                MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll(""), Normalizer.Form.NFC);
        final StringBuilder result = new StringBuilder();
        text.codePoints().forEach(cp -> {
            final String letter = new String(Character.toChars(cp));
            result.append(overrides.getOrDefault(letter, ICAO_SCRIPTS.getOrDefault(letter, letter)));
        });
        final String letters = NON_LETTERS.matcher(result.toString().toUpperCase(Locale.ROOT)).replaceAll("");
        return letters.isEmpty() ? null : letters;
    }
}
