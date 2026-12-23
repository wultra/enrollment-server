# Migration from 2.3.x to 2.4.0

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.3.x` to version `2.4.0`.


## Configuration


### ReadID Document Verification Provider

A new optional NFC document verification provider ReadID is enabled by `enrollment-server-onboarding.document-verification.provider=readid`,
see [ReadID](./Configuration-Verification-Providers.md#readid). It requires the properties `enrollment-server-onboarding.document-verification.readid.restClientConfig.baseUrl`,
`serverAccessKey` and `sdkAccessKey`, the property `sdkBaseUrl` is optional. Switch the provider only when no onboarding process is
in the `VERIFICATION_IN_PROGRESS` state. When using the ReadID provider, the operator must configure the onboarding process
with `sideCount: 1` and without `DRIVING_LICENSE`, this is not enforced by the server.

New optional ReadID properties with the prefix `enrollment-server-onboarding.document-verification.readid.`:

| Property                       | Default | Note                                                                               |
|--------------------------------|---------|------------------------------------------------------------------------------------|
| `maxSessionAge`                | `30m`   | Maximum age of the ReadID session at document submit, at most `24h`.               |
| `sessionFinishTimeout`         | `15s`   | How long the document submit waits for a busy ReadID session, at most `1m`.        |
| `extractedDataCheckEnabled`    | `true`  | Whether names and date of birth of all documents must match.                       |
| `deniedIssuingCountries`       | `UTO`   | Denied issuing countries, the default denies specimen documents.                   |
| `acceptChipAuthenticationOnly` | `false` | Whether chip authentication (EAC-CA) is accepted instead of active authentication. |
| `additionalIdCardCodes`        |         | Additional document codes (`A`, `C`) accepted as ID cards.                         |
| `deleteSessionEnabled`         | `true`  | Whether the evaluated ReadID session is deleted after the document submit.         |

The `deniedIssuingCountries` values must be ISO 3166-1 alpha-3 or ICAO 9303 codes, otherwise the application fails to start.

The ReadID server application needs the `VIEWER` and `MANAGER` roles, `MANAGER` is used to delete the evaluated sessions.

See [ReadID Configuration](./Configuration-Properties.md#readid-configuration).


## Provider Sessions for SDK Based Document Verification

Providers whose mobile SDK uploads documents directly to the provider are supported through provider sessions.
The mock provider and the ReadID provider implement it.
See [Onboarding API](./Onboarding-API.md#document-verification-by-provider-sdk) for the new `POST /api/identity/document/verify` endpoint and the SPI.


### Document Scanning Method

The response of `POST /api/configuration` contains a new attribute `documentScanningMethod`, so that mobile clients can choose how to scan documents.
The change is additive.

| Value              | Configured provider                            | Mobile client submits documents via       |
|--------------------|------------------------------------------------|-------------------------------------------|
| `IMAGE_UPLOAD`     | Provider without provider session support      | `POST /api/v2/identity/document/submit`   |
| `PROVIDER_SESSION` | Provider with provider session support         | `POST /api/identity/document/verify`      |

The mock provider supports provider sessions, so it now reports `PROVIDER_SESSION`. It still accepts image uploads
via `/api/v2/identity/document/submit`.


### Database

The table `es_document_verification` has a new nullable column `provider_session_id VARCHAR(128)` and `filename` is now nullable.
For manual changes use SQL scripts:

- [PostgreSQL script](../sql/postgresql/onboarding/migration_2.3.0_2.4.0.sql)
- [Oracle script](../sql/oracle/onboarding/migration_2.3.0_2.4.0.sql)

Downgrade to `2.3.x` is not supported once documents uploaded by a provider SDK exist, because the automatic rollback of the `filename` change fails.


### Behavior Change

`/api/identity/document/init-sdk` no longer calls the provider when the identity verification does not exist. For providers with provider session support
(including the mock provider), it is allowed only in the document upload phase of the given process, otherwise `400`.
