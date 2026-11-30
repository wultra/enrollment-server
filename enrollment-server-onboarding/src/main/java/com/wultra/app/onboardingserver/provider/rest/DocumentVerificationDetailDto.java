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

/**
 * Evaluation detail of a document verification, e.g. a failed check.
 *
 * @param type    origin of the detail, {@code provider} or {@code internal}
 * @param code    detail code, e.g. name of the failed check
 * @param message detail message, e.g. {@code Fail}
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
public record DocumentVerificationDetailDto(
        String type,
        String code,
        String message
) {}
