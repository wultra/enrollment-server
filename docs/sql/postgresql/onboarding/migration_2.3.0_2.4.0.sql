-- Changeset enrollment-server-onboarding/2.4.x/20261209-add-document-provider-session-id.xml::1::Roman Štrobl
-- Add provider_session_id column to es_document_verification table
ALTER TABLE es_document_verification ADD provider_session_id VARCHAR(128);

-- Changeset enrollment-server-onboarding/2.4.x/20261209-add-document-provider-session-id.xml::2::Roman Štrobl
-- Make filename of es_document_verification nullable, documents uploaded by a provider SDK have no filename
ALTER TABLE es_document_verification ALTER COLUMN filename DROP NOT NULL;
