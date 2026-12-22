# Changelog

All notable changes to the **Onboarding Server** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]


### Added

- Added ReadID (Signicat) NFC document verification provider module with OAuth token handling and SDK initialization, enabled by `enrollment-server-onboarding.document-verification.provider=readid` [(#2002)](https://github.com/wultra/enrollment-server/issues/2002)
- Added `POST /api/identity/document/verify` endpoint and provider session support (`es_document_verification.provider_session_id`) [(#2005)](https://github.com/wultra/enrollment-server/issues/2005)
- Added `DocumentVerificationProvider.supportsProviderSession` SPI default method [(#2005)](https://github.com/wultra/enrollment-server/issues/2005)
- Added ReadID (Signicat) session evaluation and extracted chip data mapping for NFC document verification [(#2003)](https://github.com/wultra/enrollment-server/issues/2003)
- Added ReadID (Signicat) document submit and verification with face image storage, document data crosscheck (prefix matching only for names taken from the MRZ, reported as `nameFromMrz` in the extracted data) and session deletion, configured by new `enrollment-server-onboarding.document-verification.readid.*` properties [(#2004)](https://github.com/wultra/enrollment-server/issues/2004)
- Added `documentScanningMethod` (`IMAGE_UPLOAD` or `PROVIDER_SESSION`) to the `POST /api/configuration` response so mobile clients can choose between optical and NFC document scanning [(#2039)](https://github.com/wultra/enrollment-server/issues/2039)


### Changed

- Changed `es_document_verification.filename` to nullable [(#2005)](https://github.com/wultra/enrollment-server/issues/2005)
- Changed `/api/identity/document/init-sdk` to look up the identity verification before calling the provider and, for providers with provider session support, to be allowed only in the upload phase [(#2005)](https://github.com/wultra/enrollment-server/issues/2005)
- Changed iProov enrolment to send the trusted photo with source `eid` (chip photo) when the ReadID document verification provider is used [(#2004)](https://github.com/wultra/enrollment-server/issues/2004)


### Fixed

- Fixed upscaling of trusted face photos with a custom image type, e.g. 16-bit or grey-with-alpha PNG [(#2004)](https://github.com/wultra/enrollment-server/issues/2004)


## [2.3.0] - Unreleased


### Added

- Added optional `enrollment-server-onboarding.document-verification.microblink.requiredChecks` configuration property; when set, Microblink document verification additionally requires all configured 2nd level checks to have `result=Pass` [(#1978)](https://github.com/wultra/enrollment-server/issues/1978)
- Added `details` (failed provider checks and internal required checks with their actual result, e.g. `Fail`, `NotPerformed`, `Unknown`) to `documentVerificationResult` of the `DOCUMENT_VERIFICATION_FINISHED` event and to the document in the client evaluation request (provider checks only) [(#1979)](https://github.com/wultra/enrollment-server/issues/1979)
- Added `DocumentVerificationProvider.evaluateDetails` SPI default method [(#1979)](https://github.com/wultra/enrollment-server/issues/1979)
- Added `details` (a list of fail categories, feedback codes and failed signals) of a rejected iProov presence check to the `PRESENCE_CHECK_FINISHED` event and to the audit [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)
- Added `PresenceCheckResult.details` to the presence check SPI [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)


### Changed

- Changed Microblink reject reasons to the simplified `Rejected by provider` and `Rejected by internal configuration`; the final document verification reject reason no longer contains the `uploadId=` prefix or list brackets [(#1979)](https://github.com/wultra/enrollment-server/issues/1979)
- Changed Microblink document type check to run when the document is submitted, so a mismatch is reported in `DOCUMENT_VERIFICATION_FINISHED` [(#1979)](https://github.com/wultra/enrollment-server/issues/1979)
- Moved `details` of the `PRESENCE_CHECK_FINISHED` event from `presenceCheck.details` to `presenceCheck.presenceCheckResult.details`, consistent with `DOCUMENT_VERIFICATION_FINISHED` [(#2020)](https://github.com/wultra/enrollment-server/issues/2020)
- Updated the iProov API definition to 2.20.2 and used the generated `ClaimValidateResponse` to evaluate the presence check [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)
- Changed iProov reject reason to the constant `Rejected by provider`, the legacy iProov `reason` is no longer used [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)
- Changed iProov presence check not to log, throw nor store the raw `/validate` response body, also not in `errorDetail` [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)
- Removed the repeated Microblink document type check from the final document verification; it is performed only on submit [(#1995)](https://github.com/wultra/enrollment-server/issues/1995)
- Updated the Docker base images to `jre-semeru-25-liquibase-4_10` and `jre-semeru-25_9` with glibc security fixes and the JVM DNS cache TTL set to 30 seconds
- Updated the JDBC drivers bundled in the Docker images: PostgreSQL 42.7.15, Microsoft SQL Server 13.6.3 and Oracle 23.26.4; the PostgreSQL `ssl` property now accepts only `true`, `false` or an empty value, see the migration guide


### Removed

- Removed the iProov `riskProfile` configuration property, the iProov API no longer supports it [(#1993)](https://github.com/wultra/enrollment-server/issues/1993)


### Fixed

- Fixed presence check initialization retry that skipped the iProov image enrol after a failed initialization and then failed with `invalid_user_id` [(#2014)](https://github.com/wultra/enrollment-server/issues/2014)
- Fixed iProov enrol error message to contain the real enrol response; an image rejected by iProov (HTTP 400) is now reported as a presence check failure instead of a remote communication error [(#2014)](https://github.com/wultra/enrollment-server/issues/2014)
- Fixed `ProcessedDocumentDataEntity.data` column definition from `CLOB` to `BLOB` for Hibernate-generated schemas; no database migration is needed [(#2023)](https://github.com/wultra/enrollment-server/issues/2023)
-  Fixed SQL Server migrations that failed when removing `es_document_data.activation_id` or changing the default of `es_document_result.anonymized`, and fixed rollback testing on an empty SQL Server database [(#2044)](https://github.com/wultra/enrollment-server/issues/2044)


## [2.2.9] - 2026-12-16

### Changed

- Changed the Microblink `default-headers` property from a map to a list of `name` / `value` pairs, so the headers can be set via environment variables without hyphens in the variable name (e.g. in Azure App Service) [(#2035)](https://github.com/wultra/enrollment-server/issues/2035)


## [2.2.8] - 2026-12-16

### Added

- Added `enrollment-server-onboarding.document-verification.microblink.default-headers.*` property for custom HTTP headers sent to Microblink, e.g. `Microblink-Verify-Version` [(#2033)](https://github.com/wultra/enrollment-server/issues/2033)


## [2.2.7] - 2026-11-19


### Changed

- Changed Microblink document verification decision to use the `verification.recommendedOutcome` response field; only `Accept` is considered successful [(#1962)](https://github.com/wultra/enrollment-server/issues/1962)
- Changed default Microblink request `useCase.manualReviewStrategy` to `Never` [(#1962)](https://github.com/wultra/enrollment-server/issues/1962)
- Changed the response for remote communication failures in onboarding process steps from `ERROR_GENERIC` (HTTP 500) to `REMOTE_COMMUNICATION_ERROR` (HTTP 409), consistent with other endpoints [(#1965)](https://github.com/wultra/enrollment-server/issues/1965)


### Fixed

- Fixed the build time in `/actuator/info` showing `1980-02-01` when built with Maven 3.10 or newer [(#1971)](https://github.com/wultra/enrollment-server/issues/1971)
- Fixed identity verification status staying `FAILED` after `/api/identity/cleanup` and a new `/api/onboarding/start` of re-KYC with an existing activation; the status is now `NOT_INITIALIZED` so the client can call `/api/identity/init` [#1983](https://github.com/wultra/enrollment-server/issues/1983)
- Fixed identity verification attempt limits, resets, and cleanup affecting other processes on the same activation. A new re-KYC process no longer inherits attempts from previous processes, and cleanup only affects the latest verification of the requested process. Added a database index for verification lookups by process ID [(#1983)](https://github.com/wultra/enrollment-server/issues/1983)
- Fixed automatic personal-data cleanup not running with the default retention configuration [(#1934)](https://github.com/wultra/enrollment-server/issues/1934)
- Fixed `NullPointerException` when starting onboarding repeatedly for identification data not matching any user [(#1948)](https://github.com/wultra/enrollment-server/issues/1948)
- Fixed Microblink reject reason codes and messages in the events documentation to match the API version in use [(#1954)](https://github.com/wultra/enrollment-server/issues/1954)
- Fixed state machine scheduler logging state changes of identity verifications whose state did not change; polling without a state change is now logged at `DEBUG` level [(#1958)](https://github.com/wultra/enrollment-server/issues/1958)
- Fixed silently ignored failure of deleting an already existing iProov user, which led to `already_enrolled` errors in the presence check [(#1965)](https://github.com/wultra/enrollment-server/issues/1965)


## [2.2.5] - 2026-10-01

### Changed

- Changed `documentVerificationResult.country` in `DOCUMENT_VERIFICATION_FINISHED` event to the country extracted by the verification provider instead of the value submitted by the mobile client [(#1919)](https://github.com/wultra/enrollment-server/issues/1919)


### Fixed

- Fixed default logging silently dropping `kv()` structured log data [(#1909)](https://github.com/wultra/enrollment-server/issues/1909)
- Fixed `timestamp` in process events being serialized as a numeric array instead of an ISO-8601 UTC string [(#1923)](https://github.com/wultra/enrollment-server/issues/1923)
- Fixed empty `documentVerificationResult.rawData` in `DOCUMENT_VERIFICATION_FINISHED` event and published it as a JSON object instead of a string [(#1917)](https://github.com/wultra/enrollment-server/issues/1917)
- Fixed `DOCUMENT_VERIFICATION_FINISHED` event being published twice for two-sided documents; a single event represented by the side with the worst outcome is published including images of both sides [(#1927)](https://github.com/wultra/enrollment-server/issues/1927)
- Fixed `documentVerificationId` in `FINAL_DOCUMENT_VERIFICATION_FINISHED` event containing the identity verification ID; it now contains the ID of the representative document selected by the same rules as for `DOCUMENT_VERIFICATION_FINISHED` [(#1931)](https://github.com/wultra/enrollment-server/issues/1931)


## [2.2.4] - 2026-09-03


### Fixed

- Published `DOCUMENT_VERIFICATION_FINISHED` events for documents rejected or failed during upload and preserved rejection reasons [(#1894)](https://github.com/wultra/enrollment-server/issues/1894)


## [2.2.3] 2026-08-18


### Added

- Added support for identity verification using an existing active activation [(#1852)](https://github.com/wultra/enrollment-server/issues/1852)


### Fixed

- Fixed 500 error on `/api/identity/status` during reKYC when multiple onboarding processes exist for the same activation ID [(#1864)](https://github.com/wultra/enrollment-server/issues/1864)
- Fixed `/api/identity/status` to return the latest identity verification attempt for the latest onboarding process during reKYC [(#1869)](https://github.com/wultra/enrollment-server/issues/1869)


## [2.2.2] - 2026-08-18


### Fixed

- Fix parsing for documents without an expiration date. [(#1875)](https://github.com/wultra/enrollment-server/issues/1875)


## [2.2.0] - 2026-07-21

### Added

- Added Bean Validation for the REST API [(#1466)](https://github.com/wultra/enrollment-server/issues/1466)
- Added validation for `OnboardingProcessConfigurationValue` [(#1571)](https://github.com/wultra/enrollment-server/issues/1571)

### Changed

- Upgraded Docker base image to OpenJDK 25 [(#1804)](https://github.com/wultra/enrollment-server/issues/1804)
- Proceed with identity verification to the next stage once the required number of accepted documents is met, even if some documents failed [(#1783)](https://github.com/wultra/enrollment-server/issues/1783)
- Use `StructuredLogging` instead of `StructuredArguments` directly [(#1795)](https://github.com/wultra/enrollment-server/issues/1795)
- Changed iProov `resource` attribute value [(#1791)](https://github.com/wultra/enrollment-server/issues/1791)
- Publish event types of `DOCUMENT_VERIFICATION_FINISHED`, `FINAL_DOCUMENT_VERIFICATION_FINISHED`, `PRESENCE_CHECK_FINISHED` and `PROCESS_FINISHED` [(#1751)](https://github.com/wultra/enrollment-server/issues/1751)
- Refactored state machine configuration, limited `EVENT_NEXT_STATE` and sped up processing [(#1592)](https://github.com/wultra/enrollment-server/issues/1592)
- Refactored state machine service to improve batch processing and remove `ProcessIdentifierGuard` [(#1619)](https://github.com/wultra/enrollment-server/issues/1619)
- Migrated to Spring Boot 4 and Jackson 3 [(#1775)](https://github.com/wultra/enrollment-server/issues/1775)
- Migrated Spring Retry to Spring Framework Retry [(#1784)](https://github.com/wultra/enrollment-server/issues/1784)
- Changed field for parsing Microblink document extracted data [(#1760)](https://github.com/wultra/enrollment-server/issues/1760)
- Added Microblink use case configuration property [(#1616)](https://github.com/wultra/enrollment-server/issues/1616)
- Updated User Data Store integration to fetch data and call create document [(#1723)](https://github.com/wultra/enrollment-server/issues/1723) [(#1724)](https://github.com/wultra/enrollment-server/issues/1724)
- Made `ProcessEventRequest.externalUserId` nullable [(#1803)](https://github.com/wultra/enrollment-server/issues/1803)
- Improved structured log quality [(#1773)](https://github.com/wultra/enrollment-server/issues/1773)
- Consolidated changelogs to strict Keep a Changelog 1.1.0 [(#1811)](https://github.com/wultra/enrollment-server/issues/1811)

### Removed

- Removed `Serializable` from JPA entities [(#1425)](https://github.com/wultra/enrollment-server/issues/1425)
- Removed property `enrollment-server-onboarding.identity-verification.enabled` [(#1788)](https://github.com/wultra/enrollment-server/issues/1788)

### Fixed

- Include `id` and `timestamp` in the outgoing process event request [(#1751)](https://github.com/wultra/enrollment-server/issues/1751)
- Fixed issues found by Coverity scan [(#1832)](https://github.com/wultra/enrollment-server/issues/1832)
- Fixed Microblink null pointer dereferences [(#1718)](https://github.com/wultra/enrollment-server/issues/1718)
- Fixed process failing for specific ESO configuration [(#1730)](https://github.com/wultra/enrollment-server/issues/1730)
- Fixed event publishing after onboarding process success is committed [(#1725)](https://github.com/wultra/enrollment-server/issues/1725)
- Removed duplicated `es_document_data` index [(#1752)](https://github.com/wultra/enrollment-server/issues/1752)
- Fixed `onFail=MARK_RAN` in Liquibase preconditions for processed document data table [(#1786)](https://github.com/wultra/enrollment-server/issues/1786)
- Fixed `Hash#sha256` throwing `CryptoProviderException` [(#1756)](https://github.com/wultra/enrollment-server/issues/1756)
- Configured annotationProcessorPaths for Lombok in maven-compiler-plugin [(#1781)](https://github.com/wultra/enrollment-server/issues/1781)
- Populated message field for structured (kv) log calls [(#1819)](https://github.com/wultra/enrollment-server/issues/1819)

[unreleased]: https://github.com/wultra/enrollment-server/compare/2.3.0...HEAD
[2.3.0]: https://github.com/wultra/enrollment-server/compare/2.2.9...2.3.0
[2.2.9]: https://github.com/wultra/enrollment-server/compare/2.2.8...2.2.9
[2.2.8]: https://github.com/wultra/enrollment-server/compare/2.2.7...2.2.8
[2.2.7]: https://github.com/wultra/enrollment-server/compare/2.2.6...2.2.7
[2.2.6]: https://github.com/wultra/enrollment-server/compare/2.2.5...2.2.6
[2.2.5]: https://github.com/wultra/enrollment-server/compare/2.2.4...2.2.5
[2.2.4]: https://github.com/wultra/enrollment-server/compare/2.2.3...2.2.4
[2.2.3]: https://github.com/wultra/enrollment-server/compare/2.2.2...2.2.3
[2.2.2]: https://github.com/wultra/enrollment-server/compare/2.2.0...2.2.2
[2.2.0]: https://github.com/wultra/enrollment-server/compare/2.1.1...2.2.0
