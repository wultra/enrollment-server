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

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests verifying that {@link ProcessEventRequestDto} serializes
 * to the JSON shape documented in {@code docs/onboarding/Events.md}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
class ProcessEventRequestDtoSerializationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .enable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    void testSerializeDocumentVerificationDetail() {
        final var dto = List.of(
                new DocumentVerificationDetailDto(DocumentVerificationDetailDto.Type.PROVIDER, "MatchCheck", "Fail"),
                new DocumentVerificationDetailDto(DocumentVerificationDetailDto.Type.INTERNAL, "DataIntegrityCheck", "Fail"));

        final String json = objectMapper.writeValueAsString(dto);

        assertEquals(objectMapper.readTree("""
                [
                  {"type": "provider", "code": "MatchCheck", "message": "Fail"},
                  {"type": "internal", "code": "DataIntegrityCheck", "message": "Fail"}
                ]"""), objectMapper.readTree(json));
    }

    @Test
    void testSerializeProcessFinished() {
        final var dto = new ProcessEventRequestDto();
        dto.setId("790c5d2d-0a30-4850-9fc8-b3889563d833");
        dto.setTimestamp(OffsetDateTime.parse("2026-06-17T10:46:15Z").toInstant());
        dto.setProcessId("8b2dfae4-d955-4d8f-a95b-2d9c5a4b0e26");
        dto.setProcessType("onboarding");
        dto.setIdentityVerificationId("d3827099-3b6c-4df9-887d-4eac402fc4f9");
        dto.setUserId("40405309-6406-4d6b-b4ef-642e52ac44f4");
        dto.setExternalUserId("629199e8-aa0d-4fc0-911c-089d53e0f608");
        dto.setType(EventTypeDto.PROCESS_FINISHED);
        dto.setEventData(ProcessFinishedEventDataDto.builder()
                .process(ProcessFinishedEventDataDto.ProcessInfo.builder()
                        .status("FINISHED")
                        .errorDetail(null)
                        .deviceData(ProcessFinishedEventDataDto.DeviceData.builder()
                                .locale("EN")
                                .ipAddress(null)
                                .httpUserAgent(null)
                                .fdsData(Map.of("fdsIdentifier", "42"))
                                .build())
                        .build())
                .build());

        final String expectedJson = """
                {
                  "id": "790c5d2d-0a30-4850-9fc8-b3889563d833",
                  "timestamp": "2026-06-17T10:46:15Z",
                  "processId": "8b2dfae4-d955-4d8f-a95b-2d9c5a4b0e26",
                  "processType": "onboarding",
                  "identityVerificationId": "d3827099-3b6c-4df9-887d-4eac402fc4f9",
                  "userId": "40405309-6406-4d6b-b4ef-642e52ac44f4",
                  "externalUserId": "629199e8-aa0d-4fc0-911c-089d53e0f608",
                  "type": "PROCESS_FINISHED",
                  "eventData": {
                    "process": {
                      "status": "FINISHED",
                      "errorDetail": null,
                      "deviceData": {
                        "locale": "EN",
                        "ipAddress": null,
                        "httpUserAgent": null,
                        "fdsData": {"fdsIdentifier": "42"}
                      }
                    }
                  }
                }
                """;

        assertJsonEquals(expectedJson, objectMapper.writeValueAsString(dto));
    }

    @Test
    void testSerializeDocumentVerificationFinished() {
        final var dto = new ProcessEventRequestDto();
        dto.setProcessId("p1");
        dto.setProcessType("onboarding");
        dto.setIdentityVerificationId("iv1");
        dto.setUserId("u1");
        dto.setExternalUserId("eu1");
        dto.setType(EventTypeDto.DOCUMENT_VERIFICATION_FINISHED);
        dto.setEventData(DocumentVerificationFinishedEventDataDto.builder()
                .documentVerification(DocumentVerificationFinishedEventDataDto.DocumentVerification.builder()
                        .documentVerificationId("dv-1")
                        .documentId("d-1")
                        .status("ACCEPTED")
                        .rejectReason(null)
                        .errorDetail(null)
                        .provider("Microblink")
                        .score(9)
                        .documentVerificationResult(DocumentVerificationFinishedEventDataDto.DocumentVerificationResult.builder()
                                .type("ID_CARD")
                                .country("CZ")
                                .data(DocumentVerificationFinishedEventDataDto.DocumentData.builder()
                                        .surname("Doe")
                                        .givenNames("John")
                                        .dateOfBirth("1980-01-01")
                                        .documentNumber("AB123456")
                                        .build())
                                .images(List.of(DocumentVerificationFinishedEventDataDto.DocumentImage.builder()
                                        .type("FACE")
                                        .data("base64data")
                                        .build()))
                                .rawData(Map.of("foo", "bar"))
                                .build())
                        .build())
                .build());

        final String json = objectMapper.writeValueAsString(dto);

        // verify event data shape only (other generic fields covered by previous test)
        final var node = objectMapper.readTree(json).path("eventData").path("documentVerification");
        assertEquals("dv-1", node.path("documentVerificationId").asString());
        assertEquals("d-1", node.path("documentId").asString());
        assertEquals("ACCEPTED", node.path("status").asString());
        assertEquals("Microblink", node.path("provider").asString());
        assertEquals(9, node.path("score").asInt());
        assertEquals("ID_CARD", node.path("documentVerificationResult").path("type").asString());
        assertEquals("CZ", node.path("documentVerificationResult").path("country").asString());
        assertEquals("Doe", node.path("documentVerificationResult").path("data").path("surname").asString());
        assertEquals("FACE", node.path("documentVerificationResult").path("images").path(0).path("type").asString());
        assertEquals("bar", node.path("documentVerificationResult").path("rawData").path("foo").asString());
    }

    @Test
    void testSerializeFinalDocumentVerificationFinished() {
        final var dto = new ProcessEventRequestDto();
        dto.setType(EventTypeDto.FINAL_DOCUMENT_VERIFICATION_FINISHED);
        dto.setEventData(FinalDocumentVerificationFinishedEventDataDto.builder()
                .finalDocumentVerification(FinalDocumentVerificationFinishedEventDataDto.FinalDocumentVerification.builder()
                        .documentVerificationId("dv-final-1")
                        .status("REJECTED")
                        .rejectReason("crosscheck failed")
                        .errorDetail(null)
                        .provider("Microblink")
                        .documentIds(List.of("d-1", "d-2"))
                        .build())
                .build());

        final var node = objectMapper.readTree(objectMapper.writeValueAsString(dto))
                .path("eventData").path("finalDocumentVerification");
        assertEquals("dv-final-1", node.path("documentVerificationId").asString());
        assertEquals("REJECTED", node.path("status").asString());
        assertEquals("crosscheck failed", node.path("rejectReason").asString());
        assertEquals("Microblink", node.path("provider").asString());
        assertEquals(2, node.path("documentIds").size());
        assertEquals("d-1", node.path("documentIds").path(0).asString());
        assertEquals("d-2", node.path("documentIds").path(1).asString());
    }

    @Test
    void testSerializePresenceCheckFinished() {
        final var dto = new ProcessEventRequestDto();
        dto.setType(EventTypeDto.PRESENCE_CHECK_FINISHED);
        dto.setEventData(PresenceCheckFinishedEventDataDto.builder()
                .presenceCheck(PresenceCheckFinishedEventDataDto.PresenceCheck.builder()
                        .status("ACCEPTED")
                        .rejectReason(null)
                        .errorDetail(null)
                        .provider("iProov")
                        .score(8)
                        .presenceCheckResult(PresenceCheckFinishedEventDataDto.PresenceCheckResult.builder()
                                .frame("base64frame")
                                .build())
                        .build())
                .build());

        final var node = objectMapper.readTree(objectMapper.writeValueAsString(dto))
                .path("eventData").path("presenceCheck");
        assertEquals("ACCEPTED", node.path("status").asString());
        assertEquals("iProov", node.path("provider").asString());
        assertEquals(8, node.path("score").asInt());
        assertEquals("base64frame", node.path("presenceCheckResult").path("frame").asString());
    }

    @Test
    void testSerializePresenceCheckFinished_rejectedWithDetails() {
        final var dto = new ProcessEventRequestDto();
        dto.setType(EventTypeDto.PRESENCE_CHECK_FINISHED);
        dto.setEventData(PresenceCheckFinishedEventDataDto.builder()
                .presenceCheck(PresenceCheckFinishedEventDataDto.PresenceCheck.builder()
                        .status("REJECTED")
                        .rejectReason("Rejected by provider")
                        .provider("iProov")
                        .details(PresenceCheckFinishedEventDataDto.Details.builder()
                                .failCategories(List.of("user_related_issue"))
                                .feedbackCodes(List.of("user_obscured_face"))
                                .signals(PresenceCheckFinishedEventDataDto.Signals.builder()
                                        .antiSpoofing(true)
                                        .frameQuality(PresenceCheckFinishedEventDataDto.FrameQuality.builder()
                                                .blur("not_available")
                                                .lighting("Poor")
                                                .build())
                                        .build())
                                .build())
                        .build())
                .build());

        final var node = objectMapper.readTree(objectMapper.writeValueAsString(dto))
                .path("eventData").path("presenceCheck");
        assertEquals("Rejected by provider", node.path("rejectReason").asString());
        final var details = node.path("details");
        assertEquals("user_related_issue", details.path("failCategories").path(0).asString());
        assertEquals("user_obscured_face", details.path("feedbackCodes").path(0).asString());
        final var signals = details.path("signals");
        assertTrue(signals.path("antiSpoofing").asBoolean());
        assertTrue(signals.path("matching").isMissingNode());
        assertEquals("not_available", signals.path("frameQuality").path("blur").asString());
        assertEquals("Poor", signals.path("frameQuality").path("lighting").asString());
        assertTrue(signals.path("frameQuality").path("pose").isMissingNode());
    }

    @Test
    void testSerializePresenceCheckFinished_emptyDetails() {
        final var dto = new ProcessEventRequestDto();
        dto.setType(EventTypeDto.PRESENCE_CHECK_FINISHED);
        dto.setEventData(PresenceCheckFinishedEventDataDto.builder()
                .presenceCheck(PresenceCheckFinishedEventDataDto.PresenceCheck.builder()
                        .status("REJECTED")
                        .details(PresenceCheckFinishedEventDataDto.Details.builder()
                                .failCategories(List.of())
                                .feedbackCodes(List.of())
                                .signals(PresenceCheckFinishedEventDataDto.Signals.builder().build())
                                .build())
                        .build())
                .build());

        final var details = objectMapper.readTree(objectMapper.writeValueAsString(dto))
                .path("eventData").path("presenceCheck").path("details");
        assertTrue(details.path("failCategories").isArray());
        assertEquals(0, details.path("failCategories").size());
        assertTrue(details.path("feedbackCodes").isArray());
        assertTrue(details.path("signals").isObject());
        assertEquals(0, details.path("signals").size());
    }

    private void assertJsonEquals(final String expected, final String actual) {
        assertEquals(objectMapper.readTree(expected), objectMapper.readTree(actual));
    }
}

