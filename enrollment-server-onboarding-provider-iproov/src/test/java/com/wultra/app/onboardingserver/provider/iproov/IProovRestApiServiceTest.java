/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2022 Wultra s.r.o.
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
package com.wultra.app.onboardingserver.provider.iproov;

import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.core.rest.client.base.RestClient;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import mockwebserver3.junit5.StartStop;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Test of {@link IProovRestApiService}.
 *
 * @author Lukas Lukovsky, lukas.lukovsky@wultra.com
 */
class IProovRestApiServiceTest {

    @StartStop
    private final MockWebServer mockWebServer = new MockWebServer();

    private final RestClient restClient = mock(RestClient.class);

    private IProovRestApiService tested;

    @BeforeEach
    void setup() {
        tested = createService("microblink");
    }

    private IProovRestApiService createService(final String documentVerificationProvider) {
        final IProovConfigProps configProps = new IProovConfigProps();
        configProps.setServiceBaseUrl(mockWebServer.url("/api/v2").toString());
        configProps.setApiKey("api-key");
        configProps.setApiSecret("api-secret");
        return new IProovRestApiService(configProps, restClient, WebClient.create(), documentVerificationProvider);
    }

    @ParameterizedTest
    @CsvSource({"readid, eid", "ReadID, eid", "microblink, oid", "zenid, oid", "innovatrics, oid", "'', oid"})
    void testEnrolUserImageForToken_source(final String documentVerificationProvider, final String expectedSource) throws Exception {
        final Image photo = Image.builder().data(new byte[] {1, 2, 3}).filename("photo.jpg").build();

        createService(documentVerificationProvider).enrolUserImageForToken("token", photo, createOwnerId());

        final ArgumentCaptor<MultiValueMap<String, HttpEntity<?>>> captor = ArgumentCaptor.captor();
        verify(restClient).post(eq("/claim/enrol/image"), captor.capture(), any(), any(), any());
        final HttpEntity<?> value = captor.getValue().getFirst("source");
        assertNotNull(value);
        assertEquals(expectedSource, value.getBody());
    }

    @Test
    void testDeleteUserIfAlreadyExists_userNotExists() throws Exception {
        mockWebServer.enqueue(jsonResponse(HttpStatus.BAD_REQUEST, """
                {"error": "invalid_user_id", "error_description": "User not found"}
                """));

        tested.deleteUserIfAlreadyExists(createOwnerId());

        assertRequest(HttpMethod.GET);
        assertEquals(1, mockWebServer.getRequestCount());
    }

    @Test
    void testDeleteUserIfAlreadyExists_userDeleted() throws Exception {
        mockWebServer.enqueue(jsonResponse(HttpStatus.OK, "{}"));
        mockWebServer.enqueue(jsonResponse(HttpStatus.OK, "{}"));

        tested.deleteUserIfAlreadyExists(createOwnerId());

        assertRequest(HttpMethod.GET);
        assertRequest(HttpMethod.DELETE);
    }

    @Test
    void testDeleteUserIfAlreadyExists_deleteFailed() throws Exception {
        mockWebServer.enqueue(jsonResponse(HttpStatus.OK, "{}"));
        mockWebServer.enqueue(jsonResponse(HttpStatus.INTERNAL_SERVER_ERROR, "{}"));

        final OwnerId ownerId = createOwnerId();
        assertThrows(RemoteCommunicationException.class, () -> tested.deleteUserIfAlreadyExists(ownerId));

        assertRequest(HttpMethod.GET);
        assertRequest(HttpMethod.DELETE);
    }

    @Test
    void testDeleteUserIfAlreadyExists_getUserFailed() throws Exception {
        mockWebServer.enqueue(jsonResponse(HttpStatus.INTERNAL_SERVER_ERROR, "{}"));

        final OwnerId ownerId = createOwnerId();
        assertThrows(RemoteCommunicationException.class, () -> tested.deleteUserIfAlreadyExists(ownerId));

        assertRequest(HttpMethod.GET);
        assertEquals(1, mockWebServer.getRequestCount());
    }

    @Test
    void testDeleteUserIfAlreadyExists_unexpectedErrorCode() {
        mockWebServer.enqueue(jsonResponse(HttpStatus.BAD_REQUEST, """
                {"error": "invalid_key"}
                """));

        final OwnerId ownerId = createOwnerId();
        assertThrows(RemoteCommunicationException.class, () -> tested.deleteUserIfAlreadyExists(ownerId));

        assertEquals(1, mockWebServer.getRequestCount());
    }

    @Test
    void testDeleteUserIfAlreadyExists_emptyBadRequestBody() {
        mockWebServer.enqueue(new MockResponse.Builder().code(HttpStatus.BAD_REQUEST.value()).build());

        final OwnerId ownerId = createOwnerId();
        assertThrows(RemoteCommunicationException.class, () -> tested.deleteUserIfAlreadyExists(ownerId));

        assertEquals(1, mockWebServer.getRequestCount());
    }

    @Test
    void ensureValidUserIdValueTest() {
        assertThrows(IllegalArgumentException.class, () ->
                IProovRestApiService.ensureValidUserIdValue("invalidChars,[="));

        String userIdTooLong = RandomStringUtils.secure().nextAlphabetic(IProovRestApiService.USER_ID_MAX_LENGTH + 1);
        String userIdEnsured = IProovRestApiService.ensureValidUserIdValue(userIdTooLong);
        assertEquals(IProovRestApiService.USER_ID_MAX_LENGTH, userIdEnsured.length());
    }

    private void assertRequest(final HttpMethod expectedMethod) throws InterruptedException {
        final RecordedRequest request = mockWebServer.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(request, "Expected request not received");
        assertEquals(expectedMethod.name(), request.getMethod());
        assertEquals("/api/v2/users/" + createOwnerId().getUserIdSecured(), request.getTarget());
    }

    private static MockResponse jsonResponse(final HttpStatus status, final String body) {
        return new MockResponse.Builder()
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .code(status.value())
                .build();
    }

    private static OwnerId createOwnerId() {
        final OwnerId ownerId = new OwnerId();
        ownerId.setActivationId("a1");
        ownerId.setUserId("u1");
        return ownerId;
    }
}
