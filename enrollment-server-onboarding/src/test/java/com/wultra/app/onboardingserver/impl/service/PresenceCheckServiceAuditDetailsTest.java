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

import com.wultra.app.enrollmentserver.model.integration.PresenceCheckDetail;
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
    void testCreateAuditDetails_allKinds() {
        final var details = List.of(
                PresenceCheckDetail.failCategory("user_related_issue"),
                PresenceCheckDetail.feedbackCode("user_glasses"),
                PresenceCheckDetail.failedSignal("matching"));

        final var result = PresenceCheckService.createAuditDetails(details);

        assertEquals(
                List.of(
                        mapOf("fail_categories", "user_related_issue", null),
                        mapOf("feedback_codes", "user_glasses", null),
                        mapOf("signals", "matching", "Fail")),
                result);
    }

    @Test
    void testCreateAuditDetails_empty() {
        assertEquals(List.of(), PresenceCheckService.createAuditDetails(List.of()));
    }

    @Test
    void testCreateAuditDetails_null_empty() {
        assertEquals(List.of(), PresenceCheckService.createAuditDetails(null));
    }

    private static Map<String, String> mapOf(final String type, final String code, final String message) {
        return message == null
                ? Map.of("type", type, "code", code)
                : Map.of("type", type, "code", code, "message", message);
    }
}
