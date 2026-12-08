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
package com.wultra.app.enrollmentserver.model.integration;

import lombok.Builder;
import lombok.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Diagnostic details of a rejected presence check, intended for the integrator only.
 *
 * @param failCategories high-level categories of the failure, e.g. {@code user_related_issue}; empty when not reported
 * @param feedbackCodes  specific reasons of the failure, e.g. {@code user_glasses}; empty when not reported
 * @param signals        detailed checks, individual values are {@code null} when not reported by the provider
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Builder
public record PresenceCheckDetails(
        List<String> failCategories,
        List<String> feedbackCodes,
        @NonNull Signals signals
) {

    /**
     * Normalizes missing lists to empty ones.
     */
    public PresenceCheckDetails {
        failCategories = Objects.requireNonNullElse(failCategories, List.of());
        feedbackCodes = Objects.requireNonNullElse(feedbackCodes, List.of());
    }

    /**
     * Detailed checks of the presence check, all values are optional.
     *
     * @param antiSpoofing    whether the anti-spoofing checks passed
     * @param matching        whether the face matched the enrolled image
     * @param singleFaceFound whether exactly one face was found
     * @param faceConsistent  whether the same face was present during the whole transaction
     * @param frameQuality    quality of the returned frame
     */
    @Builder
    public record Signals(
            Boolean antiSpoofing,
            Boolean matching,
            Boolean singleFaceFound,
            Boolean faceConsistent,
            FrameQuality frameQuality
    ) {}

    /**
     * Quality of the returned frame, values are passed as received, e.g. {@code Good}, {@code Poor} or {@code not_available}.
     *
     * @param blur     quality of blur
     * @param pose     quality of pose
     * @param lighting quality of lighting
     */
    @Builder
    public record FrameQuality(
            String blur,
            String pose,
            String lighting
    ) {

        /**
         * Value of a poor quality.
         */
        public static final String POOR = "Poor";
    }
}
