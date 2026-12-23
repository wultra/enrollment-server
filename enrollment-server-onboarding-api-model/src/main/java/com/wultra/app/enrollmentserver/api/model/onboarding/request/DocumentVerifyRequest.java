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

package com.wultra.app.enrollmentserver.api.model.onboarding.request;

import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.extern.jackson.Jacksonized;

/**
 * REST API request body for verification of a document uploaded by a provider SDK.
 *
 * @param processId Process ID.
 * @param type Document type, ID_CARD or PASSPORT.
 * @param providerSessionId Provider session ID.
 * @param country Country, ISO 3166-1 alpha-3.
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Schema(description = "REST API request body for verification of a document uploaded by a provider SDK")
@Builder
@Jacksonized
public record DocumentVerifyRequest(
        @Schema(description = "Process ID", example = "c3c6a4f4-9c53-4f4b-bc89-0c6c8e4dfb4a")
        @NotBlank
        String processId,

        @Schema(description = "Document type", example = "ID_CARD")
        @NotNull
        DocumentType type,

        @Schema(description = "Provider session ID", example = "0b5b3c1e-7d0a-4d6e-9c25")
        @NotBlank
        @Size(max = 128)
        @Pattern(regexp = "[A-Za-z0-9-]+")
        String providerSessionId,

        @Schema(description = "Country, ISO 3166-1 alpha-3", example = "CZE")
        @Pattern(regexp = "[A-Z]{3}")
        String country
) {
}
