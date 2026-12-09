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

package com.wultra.app.onboardingserver.impl.service;

import com.wultra.app.enrollmentserver.api.model.onboarding.request.DocumentVerifyRequest;
import com.wultra.app.enrollmentserver.model.enumeration.DocumentType;
import com.wultra.app.onboardingserver.EnrollmentServerTestApplication;
import com.wultra.app.onboardingserver.common.errorhandling.IdentityVerificationLimitException;
import com.wultra.app.onboardingserver.errorhandling.DocumentSubmitException;
import com.wultra.security.powerauth.client.model.request.ListActivationFlagsRequest;
import com.wultra.security.powerauth.client.model.response.ListActivationFlagsResponse;
import com.wultra.security.powerauth.client.v4.PowerAuthClient;
import com.wultra.security.powerauth.rest.api.spring.authentication.impl.PowerAuthApiAuthenticationImpl;
import com.wultra.security.powerauth.rest.api.spring.encryption.EncryptionContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.util.MultiValueMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Integration tests for {@link IdentityVerificationRestService#verifyDocument}.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
@SpringBootTest(classes = EnrollmentServerTestApplication.class)
@ActiveProfiles("test")
@Sql(executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@TestPropertySource(properties = "spring.task.scheduling.enabled=false")
class IdentityVerificationRestServiceVerifyDocumentIntTest {

    @Autowired
    private IdentityVerificationRestService tested;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private PowerAuthClient powerAuthClient;

    @Test
    void testVerifyDocument_accepted_presenceCheckNotInitialized() throws Exception {
        final var response = tested.verifyDocument(request("vp1", DocumentType.ID_CARD, "session-1"), context("va1"), authentication());

        assertThat(response.getStatus()).isEqualTo("OK");
        assertThat(jdbcTemplate.queryForMap("select phase, status from es_identity_verification where id = 've1'"))
                .containsEntry("PHASE", "PRESENCE_CHECK")
                .containsEntry("STATUS", "NOT_INITIALIZED");
        assertThat(jdbcTemplate.queryForMap("select filename, provider_session_id, side, status from es_document_verification where identity_verification_id = 've1'"))
                .containsEntry("FILENAME", null)
                .containsEntry("PROVIDER_SESSION_ID", "session-1")
                .containsEntry("SIDE", "FRONT")
                .containsEntry("STATUS", "ACCEPTED");
    }

    @Test
    void testVerifyDocument_rejected_phaseStaysAndRetryAllowed() throws Exception {
        tested.verifyDocument(request("vp2", DocumentType.ID_CARD, "reject-session"), context("va2"), authentication());

        assertThat(jdbcTemplate.queryForList("select status from es_document_verification where identity_verification_id = 've2'", String.class))
                .containsExactly("REJECTED");
        assertThat(jdbcTemplate.queryForMap("select phase, status from es_identity_verification where id = 've2'"))
                .containsEntry("PHASE", "DOCUMENT_UPLOAD")
                .containsEntry("STATUS", "IN_PROGRESS");

        tested.verifyDocument(request("vp2", DocumentType.ID_CARD, "session-2"), context("va2"), authentication());

        assertThat(jdbcTemplate.queryForList("select status from es_document_verification where identity_verification_id = 've2' order by timestamp_created", String.class))
                .containsExactly("REJECTED", "ACCEPTED");
        assertThat(jdbcTemplate.queryForObject("select phase from es_identity_verification where id = 've2'", String.class))
                .isEqualTo("PRESENCE_CHECK");
    }

    @ParameterizedTest
    @CsvSource({"vp3, va3, ve3, ID_CARD", "vp5, va5, ve5, DRIVING_LICENSE"})
    void testVerifyDocument_wrongPhaseOrType_documentSubmitException(final String processId, final String activationId, final String identityVerificationId, final DocumentType type) {
        assertThrows(DocumentSubmitException.class, () -> tested.verifyDocument(request(processId, type, "s"), context(activationId), authentication()));

        assertThat(jdbcTemplate.queryForObject("select count(*) from es_document_verification where identity_verification_id = ?", Integer.class, identityVerificationId))
                .isZero();
    }

    @Test
    void testVerifyDocument_uploadLimitExceeded_limitException() throws Exception {
        when(powerAuthClient.listActivationFlags(any(ListActivationFlagsRequest.class), any(MultiValueMap.class), any(MultiValueMap.class)))
                .thenReturn(new ListActivationFlagsResponse());

        assertThrows(IdentityVerificationLimitException.class, () -> tested.verifyDocument(request("vp4", DocumentType.ID_CARD, "session-4"), context("va4"), authentication()));

        assertThat(jdbcTemplate.queryForObject("select count(*) from es_document_verification where identity_verification_id = 've4'", Integer.class))
                .isEqualTo(6);
    }

    private static DocumentVerifyRequest request(final String processId, final DocumentType type, final String sessionId) {
        return DocumentVerifyRequest.builder().processId(processId).type(type).providerSessionId(sessionId).build();
    }

    private static EncryptionContext context(final String activationId) {
        return new EncryptionContext(null, activationId, null, null, null);
    }

    private static PowerAuthApiAuthenticationImpl authentication() {
        return new PowerAuthApiAuthenticationImpl();
    }
}
