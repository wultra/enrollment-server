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

import java.util.List;

/**
 * Result of the ReadID session evaluation.
 *
 * @param accepted whether the session passed all checks
 * @param retryable whether the session is not finished yet and may be evaluated later
 * @param foreign whether the session belongs to another process or was not requested, its data must not be stored
 * @param failedChecks failed checks
 * @author Roman Strobl, roman.strobl@wultra.com
 */
public record ReadIdEvaluation(boolean accepted, boolean retryable, boolean foreign, List<FailedCheck> failedChecks) {

    /**
     * Failed check.
     *
     * @param code stable code without values, safe to store
     * @param message message that may contain values, for exceptions and tests only, never store or log it
     */
    public record FailedCheck(String code, String message) {
    }
}
