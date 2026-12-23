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

package com.wultra.app.onboardingserver.common.database.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.extern.jackson.Jacksonized;

import java.time.LocalDate;

/**
 * Normalized data extracted from document.
 * <p>
 * {@code nameFromMrz} is {@code true} when the name was taken from the MRZ, which truncates long names. It is
 * {@code null} when the provider does not report the name source.
 *
 * @author Michal Rozehnal
 */
@Jacksonized
@Builder
public record DocumentExtractedDataValue(
    String givenNames,
    String surname,
    LocalDate dateOfBirth,
    String placeOfBirth,
    String country,
    String sex,
    String nationality,
    String personalNumber,
    String documentNumber,
    LocalDate dateOfIssue,
    LocalDate dateOfExpiry,
    String authority,
    @JsonInclude(JsonInclude.Include.NON_NULL)
    Boolean nameFromMrz
) {}
