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

import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.onboardingserver.common.database.entity.DocumentExtractedDataValue;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.wultra.app.onboardingserver.provider.readid.ReadIdTestSessions.ok;
import static com.wultra.app.onboardingserver.provider.readid.ReadIdTestSessions.set;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test for {@link ReadIdExtractedDataParser}, {@link ReadIdCountryCodes} and {@link ReadIdResultJsonBuilder}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
class ReadIdExtractedDataTest {

    private static final String DC = "/documentContent/";

    private final ReadIdExtractedDataParser parser = new ReadIdExtractedDataParser(new ObjectMapper());

    @Test
    void parsesIdCardWithDg11() {
        final DocumentExtractedDataValue result = parse(ok());

        assertEquals("D\u00e9rriksen J\u00e4nsen", result.surname());
        assertEquals("Timo-Ren\u00e9 H\u00c6rmanus", result.givenNames());
        assertEquals(LocalDate.of(1995, 8, 16), result.dateOfBirth());
        assertEquals(LocalDate.of(2030, 7, 13), result.dateOfExpiry());
        assertEquals("Enschede", result.placeOfBirth());
        assertEquals("M", result.sex());
        assertEquals("DEU", result.nationality());
        assertEquals("DEU", result.country());
        assertEquals("AX66K69P2", result.documentNumber());
        assertNull(result.personalNumber());
        assertNull(result.dateOfIssue());
        assertNull(result.authority());
    }

    @Test
    void parsesPassportWithDg12() {
        final DocumentExtractedDataValue result = parse(ReadIdTestSessions.load("session-passport.json"));

        assertEquals("Eriksson", result.surname());
        assertEquals("Anna Maria", result.givenNames());
        assertEquals("F", result.sex());
        assertEquals(LocalDate.of(2022, 2, 1), result.dateOfIssue());
        assertEquals("Utopia Passport Office", result.authority());
    }

    @Test
    void fallsBackToMrzPerNameField() {
        final ObjectNode session = ok();
        set(session, DC + "nameOfHolder", "Eriksen");
        set(session, DC + "gender", "female");

        final DocumentExtractedDataValue result = parse(session);

        assertEquals("Eriksen", result.surname());
        assertEquals("TIMO RENE HA", result.givenNames());
        assertEquals("F", result.sex());
    }

    @Test
    void usesMrzWhenDg11NotCovered() {
        final ObjectNode session = ReadIdTestSessions.load("session-passport.json");
        set(session, "/nfcSession/verificationStatus/hashResults/2/storedHash", "AAAA");
        set(session, DC + "primaryIdentifier", "VAN<DER<BERG<<");
        set(session, DC + "personalNumber", "123456");

        final DocumentExtractedDataValue result = parse(session);

        assertEquals("VAN DER BERG", result.surname());
        assertEquals("ANNA MARIA", result.givenNames());
        assertNull(result.placeOfBirth());
        assertNull(result.personalNumber());
        assertEquals("Utopia Passport Office", result.authority());
    }

    @Test
    void ignoresDg12WhenNotCovered() {
        final ObjectNode session = ReadIdTestSessions.load("session-passport.json");
        set(session, "/nfcSession/verificationStatus/hashResults/3/storedHash", "AAAA");

        final DocumentExtractedDataValue result = parse(session);

        assertNull(result.dateOfIssue());
        assertNull(result.authority());
    }

    @Test
    void parsesDatesAndBlankValues() {
        final ObjectNode session = ok();
        set(session, DC + "dateOfBirthWithCentury", "19950016");
        set(session, DC + "documentNumber", "");
        set(session, DC + "gender", "UNSPECIFIED");

        final DocumentExtractedDataValue result = parse(session);

        assertEquals(LocalDate.of(1995, 8, 16), result.dateOfBirth());
        assertNull(result.documentNumber());
        assertEquals("X", result.sex());

        set(session, DC + "interpretedDateOfBirth", "00.08.1995");
        set(session, DC + "interpretedDateOfExpiry", "garbage");
        set(session, DC + "gender", "OTHER");
        final DocumentExtractedDataValue invalid = parse(session);
        assertNull(invalid.dateOfBirth());
        assertNull(invalid.dateOfExpiry());
        assertNull(invalid.sex());
    }

    @Test
    void normalizesCountryCodes() {
        assertEquals("DEU", ReadIdCountryCodes.normalize("D<<"));
        assertEquals("DEU", ReadIdCountryCodes.normalize("d"));
        assertEquals("CZE", ReadIdCountryCodes.normalize("CZE"));
        for (final String british : new String[] {"GBD", "GBN", "GBO", "GBP", "GBS"}) {
            assertEquals("GBR", ReadIdCountryCodes.normalize(british));
        }
        assertEquals("XKX", ReadIdCountryCodes.normalize("RKS"));
        assertEquals("BHS", ReadIdCountryCodes.normalize("BAH"));
        assertEquals("ZWE", ReadIdCountryCodes.normalize("ZIM"));
        for (final String special : new String[] {"EUE", "UNO", "XXA", "XXX"}) {
            assertEquals(special, ReadIdCountryCodes.normalize(special));
        }
        assertNull(ReadIdCountryCodes.normalize("<<<"));
        assertNull(ReadIdCountryCodes.normalize("ZZZ"));
        assertNull(ReadIdCountryCodes.normalize(null));
    }

    @Test
    void parseExtractedDataReturnsJsonObject() {
        final String json = parser.parseExtractedData(new ReadIdSessionView(ok()));

        final JsonNode empty = ReadIdTestSessions.MAPPER.readTree(
                parser.parseExtractedData(new ReadIdSessionView(ReadIdTestSessions.MAPPER.createObjectNode())));

        assertEquals("1995-08-16", ReadIdTestSessions.MAPPER.readTree(json).path("dateOfBirth").asString());
        assertTrue(empty.propertyStream().filter(it -> !"nameFromMrz".equals(it.getKey())).allMatch(it -> it.getValue().isNull()), empty.toString());
        assertFalse(empty.path("nameFromMrz").asBoolean(true));
    }

    @Test
    void resultJsonContainsNoPersonalData() {
        final ObjectNode session = ok();
        final ReadIdSessionView view = new ReadIdSessionView(session);
        final ReadIdEvaluation evaluation = evaluation(view);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation);
        final String json = result.toString();

        assertTrue(evaluation.accepted());
        assertTrue(result.at("/evaluation/accepted").booleanValue());
        assertEquals("DEU", result.at("/session/issuingCountry").asString());
        assertEquals("I", result.at("/session/documentCode").asString());
        assertTrue(result.at("/session/hashResults/0/matches").booleanValue());
        result.at("/session").forEach(value -> assertTrue(value.isValueNode() || value.isArray(), value.toString()));
        for (final String personal : new String[] {"AX66K69P2", "rriksen", "Enschede", "19950816", "1995", "2030", "TIMO", "3z4p95elovs", "opaqueId", "6946", "Reason"}) {
            assertFalse(json.contains(personal), personal);
        }
    }

    @Test
    void resultJsonSkipsNonScalarAndOversizedValues() {
        final ObjectNode session = ok();
        set(session, "/finish", Map.of("nested", "value"));
        set(session, "/sessionType", "x".repeat(1000));
        set(session, "/serverVersion", "1".repeat(100_000));
        final ReadIdSessionView view = new ReadIdSessionView(session);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation(view));

        assertFalse(result.at("/session").has("finish"));
        assertFalse(result.at("/session").has("sessionType"));
        assertFalse(result.at("/session").has("serverVersion"));
        assertFalse(result.toString().contains("xxxx"));
    }

    @Test
    void resultJsonKeepsOnlyValidDatagroupNumbers() {
        final ObjectNode session = ok();
        set(session, "/documentContent/datagroupNumbers", List.of(1, 2, 2, 0, 16, 17, 999999));
        set(session, "/nfcSession/verificationStatus/hashResults/0/dataGroup", 0);
        set(session, "/nfcSession/verificationStatus/hashResults/1/dataGroup", 17);
        final ReadIdSessionView view = new ReadIdSessionView(session);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation(view));

        assertEquals("[1,2,16]", result.at("/session/datagroupNumbers").toString());
        final List<Integer> hashDatagroups = result.at("/session/hashResults").valueStream()
                .map(it -> it.path("dataGroup").intValue())
                .toList();
        assertFalse(hashDatagroups.contains(0));
        assertFalse(hashDatagroups.contains(17));
        assertTrue(hashDatagroups.contains(11));
    }

    @Test
    void resultJsonOmitsValuesNotMatchingTheFieldFormat() {
        final ObjectNode session = ok();
        set(session, "/nfcSession/verificationStatus/HT", "Anna Eriksson");
        set(session, "/documentContent/documentCode", "Anna Eriksson");
        final ReadIdSessionView view = new ReadIdSessionView(session);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation(view));

        assertFalse(result.at("/session").has("HT"));
        assertFalse(result.at("/session").has("documentCode"));
        assertFalse(result.toString().contains("Anna"));
    }

    @Test
    void oversizedDatagroupIdIsNotNarrowed() {
        final ObjectNode session = ok();
        set(session, "/nfcSession/verificationStatus/hashResults/0/dataGroup", 4294967297L);
        final ReadIdSessionView view = new ReadIdSessionView(session);

        assertFalse(view.hashMatches().containsKey(1));
        assertFalse(view.isCovered(1));
    }

    @Test
    void emptyHashesDoNotMatch() {
        final ObjectNode session = ok();
        set(session, "/nfcSession/verificationStatus/hashResults/2/computedHash", "");
        set(session, "/nfcSession/verificationStatus/hashResults/2/storedHash", "");
        final ReadIdSessionView view = new ReadIdSessionView(session);

        final int datagroup = session.at("/nfcSession/verificationStatus/hashResults/2/dataGroup").intValue();
        assertFalse(view.hashMatches().get(datagroup));
        assertFalse(view.isCovered(datagroup));
    }

    @Test
    void resultJsonOfRejectedSessionContainsOnlyCodes() {
        final ObjectNode session = ok();
        set(session, "/documentContent/documentCode", "V<");
        final ReadIdSessionView view = new ReadIdSessionView(session);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation(view));

        assertEquals("UNSUPPORTED_DOCUMENT", result.at("/evaluation/failedChecks/0/code").asString());
        assertFalse(result.at("/evaluation/failedChecks/0").has("message"));
    }

    @Test
    void dg1FieldsAreIgnoredWhenHashDoesNotMatch() {
        final ObjectNode session = ok();
        set(session, "/nfcSession/verificationStatus/hashResults/0/computedHash", "different");
        final DocumentExtractedDataValue result = parse(session);

        assertNull(result.dateOfBirth());
        assertNull(result.documentNumber());
        assertNull(result.dateOfExpiry());
        assertNull(result.country());
        assertNull(result.nationality());
        assertNull(result.sex());
    }

    @Test
    void malformedCountryCodeIsRejected() {
        assertNull(ReadIdCountryCodes.normalize("not-a-country"));
        assertNull(ReadIdCountryCodes.normalize("A1B"));
        assertEquals("EUE", ReadIdCountryCodes.normalize("EUE"));
    }

    @Test
    void resultJsonOfForeignSessionIsMinimal() {
        final ObjectNode session = ok();
        set(session, "/opaqueId", "other");
        final ReadIdSessionView view = new ReadIdSessionView(session);
        final ReadIdEvaluation evaluation = evaluation(view);

        final ObjectNode result = ReadIdResultJsonBuilder.toResultJson(view, evaluation);

        assertTrue(evaluation.foreign());
        assertEquals(Set.of("evaluation"), Set.copyOf(result.propertyNames()));
    }

    private DocumentExtractedDataValue parse(final ObjectNode session) {
        return parser.parse(new ReadIdSessionView(session));
    }

    private static ReadIdEvaluation evaluation(final ReadIdSessionView view) {
        return new ReadIdSessionEvaluator(Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC))
                .evaluate(ReadIdEvaluationRequest.builder().session(view)
                        .requestedSessionId("e5eb13ff-babd-428d-a9fb-ac537f5165c3").processId("6946").requestedType(DocumentType.ID_CARD)
                        .settings(new ReadIdEvaluationSettings(Duration.ofDays(7), Set.of("UTO"), false, Set.of())).build());
    }
}
