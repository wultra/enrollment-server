INSERT INTO es_onboarding_process_configuration (id, process_type, config)
VALUES (201, 'verifyDocumentTest', e'{"clientEvaluationEnabled": false}');

INSERT INTO es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
VALUES ('vp1', '{}', 'vu1', 'va1', 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), 201);

INSERT INTO es_identity_verification (id, activation_id, user_id, process_id, status, phase, timestamp_created)
VALUES ('ve1', 'va1', 'vu1', 'vp1', 'IN_PROGRESS', 'DOCUMENT_UPLOAD', now());

INSERT INTO es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
VALUES ('vp2', '{}', 'vu2', 'va2', 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), 201);

INSERT INTO es_identity_verification (id, activation_id, user_id, process_id, status, phase, timestamp_created)
VALUES ('ve2', 'va2', 'vu2', 'vp2', 'IN_PROGRESS', 'DOCUMENT_UPLOAD', now());

INSERT INTO es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
VALUES ('vp3', '{}', 'vu3', 'va3', 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), 201);

INSERT INTO es_identity_verification (id, activation_id, user_id, process_id, status, phase, timestamp_created)
VALUES ('ve3', 'va3', 'vu3', 'vp3', 'NOT_INITIALIZED', 'PRESENCE_CHECK', now());

INSERT INTO es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
VALUES ('vp4', '{}', 'vu4', 'va4', 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), 201);

INSERT INTO es_identity_verification (id, activation_id, user_id, process_id, status, phase, timestamp_created)
VALUES ('ve4', 'va4', 'vu4', 'vp4', 'IN_PROGRESS', 'DOCUMENT_UPLOAD', now());

INSERT INTO es_onboarding_process (id, identification_data, user_id, activation_id, status, error_score, custom_data, timestamp_created, process_config_id)
VALUES ('vp5', '{}', 'vu5', 'va5', 'VERIFICATION_IN_PROGRESS', 0, '{}', now(), 201);

INSERT INTO es_identity_verification (id, activation_id, user_id, process_id, status, phase, timestamp_created)
VALUES ('ve5', 'va5', 'vu5', 'vp5', 'IN_PROGRESS', 'DOCUMENT_UPLOAD', now());

INSERT INTO es_document_verification (id, activation_id, identity_verification_id, type, side, status, provider_session_id, timestamp_created, used_for_verification)
VALUES ('vd0', 'va4', 've4', 'ID_CARD', 'FRONT', 'REJECTED', 'old-0', now(), false),
       ('vd1', 'va4', 've4', 'ID_CARD', 'FRONT', 'FAILED', 'old-1', now(), false),
       ('vd2', 'va4', 've4', 'ID_CARD', 'FRONT', 'DISPOSED', 'old-2', now(), false),
       ('vd3', 'va4', 've4', 'ID_CARD', 'FRONT', 'REJECTED', 'old-3', now(), false),
       ('vd4', 'va4', 've4', 'ID_CARD', 'FRONT', 'FAILED', 'old-4', now(), false),
       ('vd5', 'va4', 've4', 'ID_CARD', 'FRONT', 'DISPOSED', 'old-5', now(), false);
