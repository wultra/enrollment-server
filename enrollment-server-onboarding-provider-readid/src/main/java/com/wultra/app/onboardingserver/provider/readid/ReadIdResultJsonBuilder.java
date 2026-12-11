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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Builds the pseudonymous JSON stored as the document result and audited. It is a whitelist copy of selected
 * session fields (bounded strings and integers only) and contains no personal data.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
public final class ReadIdResultJsonBuilder {

    private static final List<String> SESSION_FIELDS = List.of(
            "/sessionId", "/creationDate", "/finish", "/sessionType", "/serverVersion",
            "/consolidatedIdentityData/chipVerification", "/consolidatedIdentityData/chipVerificationSource",
            "/consolidatedIdentityData/chipCloneDetection", "/consolidatedIdentityData/chipCloneDetectionSource",
            "/nfcSession/documentType",
            "/nfcSession/verificationStatus/HT", "/nfcSession/verificationStatus/DS", "/nfcSession/verificationStatus/CS",
            "/nfcSession/verificationStatus/AA", "/nfcSession/verificationStatus/EACCA",
            "/documentContent/documentCode");

    private static final List<String> FOREIGN_SESSION_FIELDS = List.of("/sessionId", "/creationDate");

    private static final int MAX_TEXT_LENGTH = 128;

    private ReadIdResultJsonBuilder() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Builds the stored result JSON.
     *
     * @param session ReadID session
     * @param evaluation session evaluation
     * @return result JSON without personal data
     */
    public static ObjectNode toResultJson(final ReadIdSessionView session, final ReadIdEvaluation evaluation) {
        final JsonNodeFactory factory = JsonNodeFactory.instance;
        final ObjectNode result = factory.objectNode();

        final ObjectNode evaluationNode = result.putObject("evaluation");
        evaluationNode.put("accepted", evaluation.accepted());
        evaluationNode.put("retryable", evaluation.retryable());
        final ArrayNode failedChecks = evaluationNode.putArray("failedChecks");
        evaluation.failedChecks().forEach(check -> failedChecks.addObject().put("code", check.code()));

        final ObjectNode sessionNode = result.putObject("session");
        if (evaluation.foreign()) {
            copy(session, FOREIGN_SESSION_FIELDS, sessionNode);
            return result;
        }
        copy(session, SESSION_FIELDS, sessionNode);
        final ArrayNode datagroupNumbers = sessionNode.putArray("datagroupNumbers");
        session.ints("/documentContent/datagroupNumbers").forEach(datagroupNumbers::add);
        final ArrayNode hashResults = sessionNode.putArray("hashResults");
        session.hashMatches().forEach((datagroup, matches) -> hashResults.addObject()
                .put("dataGroup", datagroup)
                .put("matches", matches));
        final String country = ReadIdCountryCodes.normalize(session.text("/documentContent/issuingCountry"));
        if (country != null) {
            sessionNode.put("issuingCountry", country);
        }
        return result;
    }

    private static void copy(final ReadIdSessionView session, final List<String> pointers, final ObjectNode target) {
        for (final String pointer : pointers) {
            final JsonNode value = session.node(pointer);
            if (value == null) {
                continue;
            }
            final String name = pointer.substring(pointer.lastIndexOf('/') + 1);
            if (value.isString() && value.asString().length() <= MAX_TEXT_LENGTH) {
                target.put(name, value.asString());
            } else if (value.isInt()) {
                target.put(name, value.intValue());
            }
        }
    }
}
