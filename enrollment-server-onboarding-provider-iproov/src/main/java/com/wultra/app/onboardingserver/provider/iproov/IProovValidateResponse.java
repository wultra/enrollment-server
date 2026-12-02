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
package com.wultra.app.onboardingserver.provider.iproov;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetails;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Response of the iProov {@code /claim/verify/validate} call.
 * <p>
 * It is written by hand, because the iProov OpenAPI definition does not contain {@code fail_categories} and {@code feedback_codes}
 * and the values are intentionally kept as plain strings, so unknown values do not break the parsing.
 * The legacy {@code reason} and the end-user {@code user_feedback_codes} are deliberately not mapped.
 *
 * @param passed          overall result of the transaction
 * @param frameAvailable  whether a frame is available
 * @param frame           base64 encoded frame
 * @param failCategories  customer failure categories
 * @param feedbackCodes   customer feedback codes
 * @param signals         detailed checks
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record IProovValidateResponse(
        Boolean passed,
        @JsonProperty("frame_available") String frameAvailable,
        String frame,
        @JsonProperty("fail_categories") List<String> failCategories,
        @JsonProperty("feedback_codes") List<String> feedbackCodes,
        Signals signals
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Signals(
            @JsonProperty("anti_spoofing") Passed antiSpoofing,
            Passed matching,
            @JsonProperty("multiple_faces") MultipleFaces multipleFaces,
            @JsonProperty("return_frame_quality") FrameQuality returnFrameQuality,
            Passed nsfw
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Passed(Boolean passed) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MultipleFaces(
            @JsonProperty("single_face") SingleFace singleFace,
            @JsonProperty("face_consistent") Passed faceConsistent
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SingleFace(Boolean found) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record FrameQuality(String blur, String pose, String lighting) {}

    /**
     * Converts the diagnostics, missing values are mapped to empty lists and {@code null} signals.
     *
     * @return details of the rejection
     */
    PresenceCheckDetails toDetails() {
        final Optional<Signals> signalsOptional = Optional.ofNullable(signals);
        final Optional<MultipleFaces> multipleFaces = signalsOptional.map(Signals::multipleFaces);

        final PresenceCheckDetails.Signals target = PresenceCheckDetails.Signals.builder()
                .antiSpoofing(signalsOptional.map(Signals::antiSpoofing).map(Passed::passed).orElse(null))
                .matching(signalsOptional.map(Signals::matching).map(Passed::passed).orElse(null))
                .singleFaceFound(multipleFaces.map(MultipleFaces::singleFace).map(SingleFace::found).orElse(null))
                .faceConsistent(multipleFaces.map(MultipleFaces::faceConsistent).map(Passed::passed).orElse(null))
                .nsfw(signalsOptional.map(Signals::nsfw).map(Passed::passed).orElse(null))
                .frameQuality(signalsOptional.map(Signals::returnFrameQuality).map(IProovValidateResponse::convert).orElse(null))
                .build();

        return PresenceCheckDetails.builder()
                .failCategories(withoutNulls(failCategories))
                .feedbackCodes(withoutNulls(feedbackCodes))
                .signals(target)
                .build();
    }

    private static PresenceCheckDetails.FrameQuality convert(final FrameQuality source) {
        return PresenceCheckDetails.FrameQuality.builder()
                .blur(source.blur())
                .pose(source.pose())
                .lighting(source.lighting())
                .build();
    }

    // iProov may return null as the code of a processing fault
    private static List<String> withoutNulls(final List<String> source) {
        return source == null ? List.of() : source.stream().filter(Objects::nonNull).toList();
    }
}
