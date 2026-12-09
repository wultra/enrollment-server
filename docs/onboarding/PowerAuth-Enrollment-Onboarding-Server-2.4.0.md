# Migration from 2.3.x to 2.4.0

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.3.x` to version `2.4.0`.


## Configuration


### ReadID Document Verification Provider

A new optional NFC document verification provider ReadID is enabled by `enrollment-server-onboarding.document-verification.provider=readid`,
see [ReadID](./Configuration-Verification-Providers.md#readid). It requires the properties `enrollment-server-onboarding.document-verification.readid.restClientConfig.baseUrl`,
`serverAccessKey` and `sdkAccessKey`, the property `sdkBaseUrl` is optional. Switch the provider only when no onboarding process is
in the `VERIFICATION_IN_PROGRESS` state. When using the ReadID provider, the operator must configure the onboarding process
with `sideCount: 1` and without `DRIVING_LICENSE`, this is not enforced by the server.


## Provider Sessions for SDK Based Document Verification

Providers whose mobile SDK uploads documents directly to the provider are supported through provider sessions.
Currently only the mock provider implements it, ReadID NFC support is not implemented yet and `/api/identity/document/verify` returns `400` for ReadID.
See [Onboarding API](./Onboarding-API.md#document-verification-by-provider-sdk) for the new `POST /api/identity/document/verify` endpoint and the SPI.


### Database

The table `es_document_verification` has a new nullable column `provider_session_id VARCHAR(128)` and `filename` is now nullable.
For manual changes use SQL scripts:

- [PostgreSQL script](../sql/postgresql/onboarding/migration_2.3.0_2.4.0.sql)
- [Oracle script](../sql/oracle/onboarding/migration_2.3.0_2.4.0.sql)

Downgrade to `2.3.x` is not supported once documents uploaded by a provider SDK exist, because the automatic rollback of the `filename` change fails.


### Behavior Change

`/api/identity/document/init-sdk` no longer calls the provider when the identity verification does not exist. For providers with provider session support
(including the mock provider), it is allowed only in the document upload phase of the given process, otherwise `400`.
