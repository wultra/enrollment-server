/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2021 Wultra s.r.o.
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

import com.wultra.app.enrollmentserver.model.enumeration.PresenceCheckStatus;
import lombok.Data;

import java.util.List;

/**
 * Result of presence check.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@Data
public class PresenceCheckResult {

    private PresenceCheckStatus status;
    private String rejectReason;
    private String verificationResult;
    private String errorDetail;

    /**
     * Optional diagnostic details of a rejected presence check, {@code null} when the provider does not supply them,
     * empty when the provider supplies them but there is nothing to report.
     */
    private List<PresenceCheckDetail> details;

    private String extractedData;
    private Image photo;

}
