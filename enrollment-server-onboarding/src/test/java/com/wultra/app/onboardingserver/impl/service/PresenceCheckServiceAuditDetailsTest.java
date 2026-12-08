/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2026 Wultra s.r.o.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.wultra.app.onboardingserver.impl.service;

import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetails;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Test of audit details created by {@link PresenceCheckService}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
class PresenceCheckServiceAuditDetailsTest {

    @Test
    void testCreateAuditDetails_onlyFailedSignals() {
        final var details = PresenceCheckDetails.builder()
                .signals(PresenceCheckDetails.Signals.builder()
                        .antiSpoofing(true)
                        .matching(false)
                        .singleFaceFound(null)
                        .faceConsistent(false)
                        .build())
                .build();

        final Map<String, Object> result = PresenceCheckService.createAuditDetails(details);

        assertEquals(Map.of("matching", false, "faceConsistent", false), result.get("signals"));
    }

    @Test
    void testCreateAuditDetails_codesIncluded() {
        final var details = PresenceCheckDetails.builder()
                .failCategories(List.of("user_related_issue"))
                .feedbackCodes(List.of("user_glasses"))
                .signals(PresenceCheckDetails.Signals.builder().build())
                .build();

        final Map<String, Object> result = PresenceCheckService.createAuditDetails(details);

        assertEquals(List.of("user_related_issue"), result.get("failCategories"));
        assertEquals(List.of("user_glasses"), result.get("feedbackCodes"));
    }

    @Test
    void testCreateAuditDetails_missingCodes_emptyLists() {
        final var details = PresenceCheckDetails.builder()
                .signals(PresenceCheckDetails.Signals.builder().build())
                .build();

        final Map<String, Object> result = PresenceCheckService.createAuditDetails(details);

        assertEquals(List.of(), result.get("failCategories"));
        assertEquals(List.of(), result.get("feedbackCodes"));
    }

    @Test
    void testCreateAuditDetails_frameQuality_onlyPoorIsFailure() {
        final var details = PresenceCheckDetails.builder()
                .signals(PresenceCheckDetails.Signals.builder()
                        .frameQuality(PresenceCheckDetails.FrameQuality.builder()
                                .blur("not_available")
                                .pose("Acceptable")
                                .lighting("Poor")
                                .build())
                        .build())
                .build();

        final Map<String, Object> result = PresenceCheckService.createAuditDetails(details);

        assertEquals(Map.of("frameQuality", Map.of("lighting", "Poor")), result.get("signals"));
    }

    @Test
    void testCreateAuditDetails_nothingFailed_emptySignals() {
        final var details = PresenceCheckDetails.builder()
                .signals(PresenceCheckDetails.Signals.builder()
                        .antiSpoofing(true)
                        .frameQuality(PresenceCheckDetails.FrameQuality.builder()
                                .blur("Good")
                                .pose(null)
                                .lighting("not_available")
                                .build())
                        .build())
                .build();

        final Map<String, Object> result = PresenceCheckService.createAuditDetails(details);

        assertEquals(Map.of(), result.get("signals"));
    }
}
