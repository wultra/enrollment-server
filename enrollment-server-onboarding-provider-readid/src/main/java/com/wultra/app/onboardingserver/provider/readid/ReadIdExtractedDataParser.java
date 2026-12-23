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

import com.wultra.app.onboardingserver.common.database.entity.DocumentExtractedDataValue;
import lombok.AllArgsConstructor;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.Locale;

/**
 * Parser of normalized data (according to {@link DocumentExtractedDataValue}) extracted from the chip content
 * of a ReadID session. DG1, DG11 and DG12 fields are used only when the data group is read and its hash is verified.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@AllArgsConstructor
public class ReadIdExtractedDataParser {

    private static final String DOCUMENT_CONTENT = "/documentContent/";
    private static final String DISPLAY_DATE = "dd.MM.uuuu";
    private static final String CENTURY_DATE = "uuuuMMdd";
    private static final int DG1 = 1;
    private static final int DG11 = 11;
    private static final int DG12 = 12;

    private final ObjectMapper mapper;

    /**
     * Maps the session to the normalized extracted data.
     *
     * @param session ReadID session
     * @return normalized extracted data JSON
     */
    public String parseExtractedData(final ReadIdSessionView session) {
        return mapper.writeValueAsString(parse(session));
    }

    /**
     * Maps the session to the normalized extracted data.
     *
     * @param session ReadID session
     * @return normalized extracted data
     */
    public DocumentExtractedDataValue parse(final ReadIdSessionView session) {
        final boolean dg1 = session.isCovered(DG1);
        final boolean dg11 = session.isCovered(DG11);
        final boolean dg12 = session.isCovered(DG12);

        String surname = null;
        String givenNames = null;
        final String holder = dg11 ? blankToNull(session.text(DOCUMENT_CONTENT + "nameOfHolder")) : null;
        if (holder != null) {
            final int comma = holder.indexOf(',');
            surname = blankToNull(comma < 0 ? holder : holder.substring(0, comma));
            givenNames = comma < 0 ? null : blankToNull(holder.substring(comma + 1));
        }
        boolean nameFromMrz = false;
        if (dg1 && surname == null) {
            surname = mrzName(session.text(DOCUMENT_CONTENT + "primaryIdentifier"));
            nameFromMrz = surname != null;
        }
        if (dg1 && givenNames == null) {
            givenNames = mrzName(session.text(DOCUMENT_CONTENT + "secondaryIdentifier"));
            nameFromMrz |= givenNames != null;
        }

        LocalDate dateOfBirth = dg1 ? session.date(DOCUMENT_CONTENT + "dateOfBirthWithCentury", CENTURY_DATE) : null;
        if (dg1 && dateOfBirth == null) {
            dateOfBirth = session.date(DOCUMENT_CONTENT + "interpretedDateOfBirth", DISPLAY_DATE);
        }

        return DocumentExtractedDataValue.builder()
                .surname(surname)
                .givenNames(givenNames)
                .dateOfBirth(dateOfBirth)
                .placeOfBirth(dg11 ? blankToNull(session.text(DOCUMENT_CONTENT + "placeOfBirth")) : null)
                .country(dg1 ? ReadIdCountryCodes.normalize(session.text(DOCUMENT_CONTENT + "issuingCountry")) : null)
                .sex(dg1 ? sex(session.text(DOCUMENT_CONTENT + "gender")) : null)
                .nationality(dg1 ? ReadIdCountryCodes.normalize(session.text(DOCUMENT_CONTENT + "nationality")) : null)
                .personalNumber(dg11 ? blankToNull(session.text(DOCUMENT_CONTENT + "personalNumber")) : null)
                .documentNumber(dg1 ? blankToNull(session.text(DOCUMENT_CONTENT + "documentNumber")) : null)
                .dateOfIssue(dg12 ? session.date(DOCUMENT_CONTENT + "interpretedDateOfIssue", DISPLAY_DATE) : null)
                .dateOfExpiry(dg1 ? session.date(DOCUMENT_CONTENT + "interpretedDateOfExpiry", DISPLAY_DATE) : null)
                .authority(dg12 ? blankToNull(session.text(DOCUMENT_CONTENT + "issuingAuthority")) : null)
                .nameFromMrz(nameFromMrz)
                .build();
    }

    private static String mrzName(final String value) {
        return value == null ? null : blankToNull(value.replace('<', ' ').trim());
    }

    private static String sex(final String gender) {
        if (gender == null) {
            return null;
        }
        return switch (gender.toUpperCase(Locale.ROOT)) {
            case "MALE" -> "M";
            case "FEMALE" -> "F";
            case "UNSPECIFIED" -> "X";
            default -> null;
        };
    }

    private static String blankToNull(final String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
