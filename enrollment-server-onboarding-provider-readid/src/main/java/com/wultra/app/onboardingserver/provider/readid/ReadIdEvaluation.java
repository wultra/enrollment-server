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

import lombok.Builder;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Result of the ReadID session evaluation.
 *
 * @param accepted whether the session passed all checks
 * @param retryable whether the session is not finished yet and may be evaluated later
 * @param foreign whether the session belongs to another process or was not requested, its data must not be stored
 * @param failedChecks failed checks
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Builder
public record ReadIdEvaluation(boolean accepted, boolean retryable, boolean foreign, List<FailedCheck> failedChecks) {

    /**
     * Builds the reject reason in the same form as the other providers (readable text, parts joined by {@code "; "}).
     *
     * @return reject reason or {@code null} when there is no failed check
     */
    public String rejectReason() {
        return failedChecks.isEmpty() ? null : failedChecks.stream()
                .map(FailedCheck::message)
                .collect(Collectors.joining("; "));
    }

    /**
     * Failed check.
     *
     * @param code stable code, safe to store
     * @param message fixed description without values from the session
     */
    @Builder
    public record FailedCheck(String code, String message) {
    }
}
