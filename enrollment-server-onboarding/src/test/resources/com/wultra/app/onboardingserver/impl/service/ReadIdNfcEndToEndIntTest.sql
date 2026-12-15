INSERT INTO es_onboarding_process_configuration (id, process_type, config)
VALUES (301, 'readIdNfcOneDocument', '{"clientEvaluationEnabled": false}'),
       (302, 'readIdNfcTwoDocuments', '{"clientEvaluationEnabled": false, "documents": {"totalRequiredDocumentsCount": 2, "groups": [{"requiredDocumentsCount": 2, "items": [{"type": "ID_CARD"}, {"type": "PASSPORT"}]}]}}');
