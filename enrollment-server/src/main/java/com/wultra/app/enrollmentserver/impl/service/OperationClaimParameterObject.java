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
package com.wultra.app.enrollmentserver.impl.service;

import lombok.Builder;
import lombok.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Parameter object for {@link MobileTokenService#claimOperation(OperationClaimParameterObject)}.
 *
 * @param operationId Operation ID.
 * @param language Language.
 * @param userId User identifier.
 * @param activationId Activation ID of the claiming activation, may be {@code null}.
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@Builder
public record OperationClaimParameterObject(
        @NonNull String operationId,
        @NonNull String language,
        @NonNull String userId,
        @Nullable String activationId
) {
}
