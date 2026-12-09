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

import java.time.Duration;

/**
 * ReadID OAuth access token.
 *
 * @param value Access token value.
 * @param expiresIn Lifetime of the access token.
 * @author Roman Strobl, roman.strobl@wultra.com
 */
record ReadIdToken(String value, Duration expiresIn) {

    @Override
    public String toString() {
        return "ReadIdToken[value=***, expiresIn=" + expiresIn + "]";
    }
}
