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
            Details details,
            String provider,
            Integer score,
            PresenceCheckResult presenceCheckResult
    ) {}

    @Builder
    public record PresenceCheckResult(
            String frame
    ) {}

    /**
     * Diagnostic details of a rejected presence check.
     *
     * @param failCategories high-level failure categories
     * @param feedbackCodes  specific failure reasons
     * @param signals        detailed checks
     */
    @Builder
    public record Details(
            List<String> failCategories,
            List<String> feedbackCodes,
            Signals signals
    ) {}

    /**
     * Detailed checks, values not reported by the provider are omitted.
     *
     * @param antiSpoofing    whether the anti-spoofing checks passed
     * @param matching        whether the face matched the enrolled image
     * @param singleFaceFound whether exactly one face was found
     * @param faceConsistent  whether the same face was present during the whole transaction
     * @param nsfw            whether the sensitive content filter passed
     * @param frameQuality    quality of the returned frame
     */
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Signals(
            Boolean antiSpoofing,
            Boolean matching,
            Boolean singleFaceFound,
            Boolean faceConsistent,
            Boolean nsfw,
            FrameQuality frameQuality
    ) {}

    /**
     * Quality of the returned frame.
     *
     * @param blur     quality of blur
     * @param pose     quality of pose
     * @param lighting quality of lighting
     */
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FrameQuality(
            String blur,
            String pose,
            String lighting
    ) {}
}
