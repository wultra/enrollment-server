INSERT INTO es_onboarding_process_configuration (id, process_type, config)
VALUES (301, 'readIdNfcOneDocument', '{"clientEvaluationEnabled": false}'),
       (302, 'readIdNfcTwoDocuments', '{"clientEvaluationEnabled": false, "documents": {"totalRequiredDocumentsCount": 2, "groups": [{"requiredDocumentsCount": 2, "items": [{"type": "ID_CARD"}, {"type": "PASSPORT"}]}]}}');

-- The entity declares CLOB (ddl-auto only), production schema uses BLOB/BYTEA; H2 would corrupt the binary DG2 face image.
ALTER TABLE es_processed_document_data ALTER COLUMN data SET DATA TYPE BLOB;
