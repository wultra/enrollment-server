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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test of {@link ReadIdNameMatcher}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdNameMatcherTest {

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "Müller,                   false, MUELLER,              false, true",
            "Müller,                   false, MULLER,               false, true",
            "Novák,                    false, NOVAK,                false, true",
            "Jan-Erik,                 false, JAN ERIK,             false, true",
            "Alexandra Kateřina Marie, false, ALEXANDRA KATERINA M, true,  true",
            "ALEXANDRA KATERINA M,     true,  Alexandra Kateřina,   false, false",
            "JAN,                      false, JANA,                 false, false",
            "NOVAK,                    false, NOVAKOVA,             false, false",
            "Łukasz,                   false, LUKASZ,               false, true",
            "Đorđe,                    false, DORDE,                false, true",
            "Щербина,                  false, SHCHERBINA,           false, true",
            "Йован Ђорђевић,           false, IOVAN DORDEVIC,       false, true",
            "Йован Ђорђевић,           false, JOVAN DJORDJEVIC,     false, false",
            "Българов,                 false, BALGAROV,             false, true",
            "Παπαδόπουλος,             false, PAPADOPOULOS,         false, true",
            "Παπαδόπουλος,             false, PAPADOPOYLOS,         false, true",
            "Ħamrun,                   false, HAMRUN,               false, true",
            "Ŋaŋga,                    false, NANGA,                false, true",
            "小明,                      false, 小红,                  false, false",
            "小明,                      false, 小明,                  false, true",
            "Müller,                   false, MEIER,                false, false",
            "null,                     false, null,                 false, false",
            "'',                       false, '',                   true,  false",
            "' ',                      false, ' ',                  false, false",
            "'-',                      false, NOVAK,                false, false"
    })
    void matchesNames(final String first, final boolean firstTruncated, final String second, final boolean secondTruncated, final boolean expected) {
        assertThat(ReadIdNameMatcher.matches(first, firstTruncated, second, secondTruncated)).isEqualTo(expected);
        assertThat(ReadIdNameMatcher.matches(second, secondTruncated, first, firstTruncated)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "NOVAKOVA,                       ALEXANDRA KATERINA M,  true",
            "NOVAKOVA,                       ALEXANDRA KATERINA MA, true",
            "VANDERHOEVENBROEK,              JOHANNES MARTIN ALEX,  true",
            "NOVAKOVA,                       ALEXANDRA,             false",
            "NOVÁKOVÁ,                       ALEXANDRA KATERINA M,  false",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZABCD, null,                  true",
            "null,                           ALEXANDRA,             false"
    })
    void detectsNamesFillingTheMrzNameField(final String surname, final String givenNames, final boolean expected) {
        assertThat(ReadIdNameMatcher.isTruncatedMrzName(surname, givenNames)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "null, true",
            "'',   true",
            "' ',  true",
            "'-',  true",
            "Ä,    false",
            "小明,  false",
            "ANNA, false"
    })
    void detectsEmptyNames(final String value, final boolean expected) {
        assertThat(ReadIdNameMatcher.isEmpty(value)).isEqualTo(expected);
    }
}
