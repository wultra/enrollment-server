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
 *
 */
package com.wultra.app.onboardingserver.provider.model.request;

import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetail;
import com.wultra.core.annotations.PublicApi;
import lombok.Builder;
import lombok.NonNull;

import java.util.List;

/**
 * {@link EventData} for {@link EventType#PRESENCE_CHECK_FINISHED}.
 * Contains the results of the presence check verification provider.
 * The {@code details} are present only if the provider supplied diagnostics of a rejection.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Builder
@PublicApi
public record PresenceCheckFinishedEventData(
        @NonNull EventStatus status,
        String rejectReason,
        String errorDetail,
        List<PresenceCheckDetail> details,
        @NonNull String provider,
        @NonNull Integer score,
        PresenceCheckResult presenceCheckResult
) implements EventData {

    @Builder
    @PublicApi
    public record PresenceCheckResult(
            String frame
    ) {}
}
