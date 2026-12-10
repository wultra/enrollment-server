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
package com.wultra.app.onboardingserver.provider.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.util.List;


/**
 * {@link EventDataDto} for {@link EventTypeDto#PRESENCE_CHECK_FINISHED}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Builder
record PresenceCheckFinishedEventDataDto(PresenceCheck presenceCheck) implements EventDataDto {

    @Builder
    public record PresenceCheck(
            String status,
            String rejectReason,
            String errorDetail,
            List<Detail> details,
            String provider,
            Integer score,
            PresenceCheckResult presenceCheckResult
    ) {}

    @Builder
    public record PresenceCheckResult(
            String frame
    ) {}

    /**
     * Diagnostic detail of a rejected presence check.
     *
     * @param type    kind of the detail: {@code fail_categories}, {@code feedback_codes} or {@code signals}
     * @param code    detail code
     * @param message detail message, e.g. {@code Fail}, omitted when there is none
     */
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detail(
            String type,
            String code,
            String message
    ) {}
}
