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

import lombok.NonNull;

/**
 * Diagnostic detail of a rejected presence check, intended for the integrator only.
 *
 * @param type    kind of the detail
 * @param code    detail code, e.g. {@code user_related_issue} or name of the failed signal
 * @param message detail message, e.g. {@code Fail}, {@code null} when there is none
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
public record PresenceCheckDetail(
        @NonNull Type type,
        @NonNull String code,
        String message
) {

    /**
     * Message used for failed signals.
     */
    public static final String MESSAGE_FAIL = "Fail";

    /**
     * Kind of the detail.
     */
    public enum Type {

        /**
         * High-level category of the failure.
         */
        FAIL_CATEGORIES("fail_categories"),

        /**
         * Specific reason of the failure.
         */
        FEEDBACK_CODES("feedback_codes"),

        /**
         * Failed signal, i.e. a detailed check.
         */
        SIGNALS("signals");

        private final String value;

        Type(final String value) {
            this.value = value;
        }

        /**
         * Returns the value used in events and audit.
         *
         * @return lower case value
         */
        public String getValue() {
            return value;
        }
    }

    /**
     * Create a detail of a fail category.
     *
     * @param category fail category
     * @return new detail
     */
    public static PresenceCheckDetail failCategory(final String category) {
        return new PresenceCheckDetail(Type.FAIL_CATEGORIES, category, null);
    }

    /**
     * Create a detail of a feedback code.
     *
     * @param feedbackCode feedback code
     * @return new detail
     */
    public static PresenceCheckDetail feedbackCode(final String feedbackCode) {
        return new PresenceCheckDetail(Type.FEEDBACK_CODES, feedbackCode, null);
    }

    /**
     * Create a detail of a failed signal.
     *
     * @param signalName name of the failed signal
     * @return new detail
     */
    public static PresenceCheckDetail failedSignal(final String signalName) {
        return new PresenceCheckDetail(Type.SIGNALS, signalName, MESSAGE_FAIL);
    }
}
