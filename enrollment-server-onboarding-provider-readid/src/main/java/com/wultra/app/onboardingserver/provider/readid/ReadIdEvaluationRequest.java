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

import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import lombok.Builder;
import org.jspecify.annotations.Nullable;

/**
 * Input of the ReadID session evaluation.
 *
 * @param session ReadID session
 * @param requestedSessionId requested (canonical) session ID
 * @param processId onboarding process ID, expected as the session opaque ID
 * @param requestedType requested document type
 * @param settings evaluation settings
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Builder
public record ReadIdEvaluationRequest(
        ReadIdSessionView session,
        @Nullable String requestedSessionId,
        @Nullable String processId,
        DocumentType requestedType,
        ReadIdEvaluationSettings settings) {
}
