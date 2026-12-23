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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds the pseudonymous JSON stored as the document result and audited. It is a whitelist copy of selected
 * session fields (values matching the format of their field) and contains no personal data.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
public final class ReadIdResultJsonBuilder {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z_]{0,31}");
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern TIMESTAMP = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]{1,20}(Z|[+-][0-9:]{2,5})");
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,9}(\\.[0-9]{1,9}){0,3}(-[A-Za-z0-9]{1,16})?");
    private static final Pattern DOCUMENT_CODE = Pattern.compile("[A-Z][A-Z<]?");

    /** Copied session fields in a stable order; a value is stored only when it matches the format of its field. */
    private static final Map<String, Pattern> SESSION_FIELDS = sessionFields();

    private static Map<String, Pattern> sessionFields() {
        final Map<String, Pattern> fields = new LinkedHashMap<>();
        fields.put("/sessionId", ID);
        fields.put("/creationDate", TIMESTAMP);
        fields.put("/finish", CODE);
        fields.put("/sessionType", CODE);
        fields.put("/serverVersion", VERSION);
        fields.put("/consolidatedIdentityData/chipVerification", CODE);
        fields.put("/consolidatedIdentityData/chipVerificationSource", CODE);
        fields.put("/consolidatedIdentityData/chipCloneDetection", CODE);
        fields.put("/consolidatedIdentityData/chipCloneDetectionSource", CODE);
        fields.put("/nfcSession/documentType", CODE);
        fields.put("/nfcSession/verificationStatus/HT", CODE);
        fields.put("/nfcSession/verificationStatus/DS", CODE);
        fields.put("/nfcSession/verificationStatus/CS", CODE);
        fields.put("/nfcSession/verificationStatus/AA", CODE);
        fields.put("/nfcSession/verificationStatus/EACCA", CODE);
        fields.put("/documentContent/documentCode", DOCUMENT_CODE);
        return Collections.unmodifiableMap(fields);
    }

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

        if (evaluation.foreign()) {
            return result;
        }
        final ObjectNode sessionNode = result.putObject("session");
        copy(session, SESSION_FIELDS, sessionNode);
        final ArrayNode datagroupNumbers = sessionNode.putArray("datagroupNumbers");
        session.ints("/documentContent/datagroupNumbers").stream()
                .filter(ReadIdResultJsonBuilder::isDatagroupNumber)
                .distinct()
                .forEach(datagroupNumbers::add);
        final ArrayNode hashResults = sessionNode.putArray("hashResults");
        session.hashMatches().entrySet().stream()
                .filter(entry -> isDatagroupNumber(entry.getKey()))
                .forEach(entry -> hashResults.addObject()
                        .put("dataGroup", entry.getKey())
                        .put("matches", entry.getValue()));
        final String country = ReadIdCountryCodes.normalize(session.text("/documentContent/issuingCountry"));
        if (country != null) {
            sessionNode.put("issuingCountry", country);
        }
        return result;
    }

    /**
     * Whether the number is a valid data group number, ICAO 9303 defines data groups DG1 to DG16.
     */
    private static boolean isDatagroupNumber(final int number) {
        return number >= 1 && number <= 16;
    }

    private static void copy(final ReadIdSessionView session, final Map<String, Pattern> fields, final ObjectNode target) {
        for (final var field : fields.entrySet()) {
            final String pointer = field.getKey();
            final JsonNode value = session.node(pointer);
            if (value == null) {
                continue;
            }
            final String name = pointer.substring(pointer.lastIndexOf('/') + 1);
            if (value.isString() && field.getValue().matcher(value.asString()).matches()) {
                target.put(name, value.asString());
            }
        }
    }
}
