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

/**
 * Detail of a document verification evaluation, typically a single failed check.
 *
 * @param type    origin of the detail
 * @param code    detail code, e.g. name of the failed check
 * @param message detail message, e.g. {@code Fail}
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Builder
public record DocumentVerificationDetail(
        @NonNull Type type,
        @NonNull String code,
        @NonNull String message
) {

    /**
     * Message used for failed checks.
     */
    public static final String MESSAGE_FAIL = "Fail";

    /**
     * Origin of the detail.
     */
    public enum Type {

        /**
         * Detail derived from the response of the verification provider.
         */
        PROVIDER,

        /**
         * Detail derived from the server configuration, e.g. required checks.
         */
        INTERNAL
    }

    /**
     * Create a detail of a failed check.
     *
     * @param type origin of the detail
     * @param checkName name of the failed check
     * @return new detail
     */
    public static DocumentVerificationDetail failedCheck(final Type type, final String checkName) {
        return DocumentVerificationDetail.builder()
                .type(type)
                .code(checkName)
                .message(MESSAGE_FAIL)
                .build();
    }
}
