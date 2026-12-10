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
package com.wultra.app.onboardingserver.provider.iproov;

import com.wultra.app.enrollmentserver.model.integration.Image;
import com.wultra.app.enrollmentserver.model.integration.OwnerId;
import com.wultra.app.onboardingserver.api.errorhandling.PresenceCheckException;
import com.wultra.app.onboardingserver.common.errorhandling.RemoteCommunicationException;
import com.wultra.core.rest.client.base.RestClientException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Test for enrol failures in {@link IProovPresenceCheckProvider}.
 *
 * @author Lubos Racansky, lubos.racansky@wultra.com
 */
@ExtendWith(MockitoExtension.class)
class IProovPresenceCheckProviderEnrolTest {

    private static final String ENROL_TOKEN_RESPONSE = """
            {"token":"enrolToken","user_id":"user"}""";

    @Mock
    private IProovRestApiService iProovRestApiService;

    private IProovPresenceCheckProvider tested;

    private final OwnerId ownerId = new OwnerId();

    private final Image photo = Image.builder().filename("FaceImage.jpg").data(new byte[]{1}).build();

    @BeforeEach
    void setUp() {
        tested = new IProovPresenceCheckProvider(new ObjectMapper(), iProovRestApiService);
    }

    @Test
    void initPresenceCheck_imageRejected_presenceCheckException() throws Exception {
        final String responseBody = "{\"error\":\"no_face_found\"}";
        prepareEnrolFailure(HttpStatus.BAD_REQUEST, responseBody);

        final PresenceCheckException result = assertThrows(PresenceCheckException.class, () -> tested.initPresenceCheck(ownerId, photo));

        assertTrue(result.getMessage().contains("no_face_found"), "Message should contain the enrol response: " + result.getMessage());
        assertTrue(result.getMessage().contains("400"), "Message should contain the enrol status code: " + result.getMessage());
    }

    @Test
    void initPresenceCheck_enrolServerError_remoteCommunicationException() throws Exception {
        prepareEnrolFailure(HttpStatus.BAD_GATEWAY, "bad gateway");

        final RemoteCommunicationException result = assertThrows(RemoteCommunicationException.class, () -> tested.initPresenceCheck(ownerId, photo));

        assertTrue(result.getMessage().contains("bad gateway"), "Message should contain the enrol response: " + result.getMessage());
        assertTrue(result.getMessage().contains("502"), "Message should contain the enrol status code: " + result.getMessage());
    }

    private void prepareEnrolFailure(final HttpStatus status, final String responseBody) throws Exception {
        final RestClientException exception = mock(RestClientException.class);
        when(exception.getStatusCode()).thenReturn(status);
        when(exception.getResponse()).thenReturn(responseBody);

        when(iProovRestApiService.generateEnrolToken(ownerId)).thenReturn(ResponseEntity.ok(ENROL_TOKEN_RESPONSE));
        when(iProovRestApiService.enrolUserImageForToken("enrolToken", photo, ownerId)).thenThrow(exception);
    }

}
