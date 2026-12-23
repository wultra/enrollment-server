# Configuration of Verification Providers

This document describes configuration of providers for personal identity document verification and user presence check.

## Document Verification

The document verification process is currently supported for following providers:
- [ZenID](https://zenid.trask.cz/) - use value `zenid` in configuration
- [Innovatrics](https://www.innovatrics.com/) - use value `innovatrics` in configuration
- [Microblink](https://microblink.com/) - use value `microblink` in configuration
- [ReadID](https://www.signicat.com/) - NFC document verification, use value `readid` in configuration
- Mock - useful for simple testing and local runs - use value `mock` in configuration

### ZenID

#### API key

The authorization of all API calls is secured by an API key value. It has to be sent as the `Authorization: api_key VALUE` header value.
Check the bottom of the `Manual/Configuration` page for more details.

The API key value can be configured/get from the `Access` page configuration:
- Role to be granted: `ApiFull`
- Condition: `ApiKeyEqualsValue`
- Value: the value here is the value of the API key

#### Validators

It is recommended to create a custom validation profile. The sensitivity of selected validators can be tuned-up or disabled completely at the `Sensitivity` page.
The profile can be then set as the default or specified in the configuration properties.

#### SDK Initialization

When calling `document-verification/init-sdk` following implementation fields are used:
- Init token - send a token value `sdk-init-token` in the request body `attributes` map field
- SDK response - receive the value under `zenid-sdk-init-response` from the response `attributes` map field

### Innovatrics

Innovatrics documentation for developers can be found at [this link](https://developers.innovatrics.com/digital-onboarding/technical/remote/dot-dis/latest/documentation/).

#### OCR Threshold

During a document validation Innovatrics provides a list of fields extracted from the document, that have OCR
confidence lower than configurable threshold. If the list is not empty, there is a high probability that some
information is read incorrectly. For that reason, this document will be rejected. The OCR confidence threshold is `0.92`
by default, and can be tuned using `innovatrics.dot.dis.customer.document.inspection.ocr-text-field-threshold`.

#### Text Consistency

For each document Innovatrics tries to read visual zone, machine-readable zone and barcode. These isolated parts are
cross-checked during a document validation by Innovatrics. If there are inconsistency between visual zone and
machine-readable zone, or between visual-zone and barcode, the document will be rejected. However, some editions of
identification documents are inconsistent by design. To prevent false rejection of those document modify the
configuration.   
Following example excludes `issuingAuthority` field of Czech identity card 2005 edition from text consistency check:

```yml
innovatrics:
  dot:
    dis:
      customer:
        document:
          inspection:
            text-consistency-check:
              CZE_identity-card_2005-01-01:
                exclusions:
                  - issuingAuthority
```

The format of the document name is `{country}_{type}_{edition}` according to the response of `/metadata` request.


### Microblink

The BlinkID component from Microblink is used for document verification. For details, see [the official Microblink documentation](https://blinkidverify.docs.microblink.com/docs/docver/overview/intro).
It is single REST API endpoint `POST /api/v2/docver` protected by Basic Auth. See [the endpoint specification](https://blinkidverify.docs.microblink.com/docs/docver/api-docs/api-v2).

When documents are uploaded via the onboarding server `POST /api/v2/identity/document/submit` endpoint, the document images are saved in the `es_document_data` database table.
Then, the Microblink endpoint is called for each document type to fetch the verification result. The processed images from the response (cropped document photos and the face photo) are saved
in the `es_processed_document_data` database table. See the [Request configuration](#request-configuration) section to control Microblink verification and the returned data.

The document is considered successfully verified only when the Microblink response field `verification.recommendedOutcome` is `Accept`. Any other value
(see [RecommendedOutcome](https://docs.microblink.com/verify/api/ref/v2#models/RecommendedOutcome)) or a missing value results in rejection of the document.

Optionally, an additional, stricter condition can be configured via `enrollment-server-onboarding.document-verification.microblink.requiredChecks`
(comma-separated list of check names, e.g. `DataIntegrityCheck,GenerativeAiCheck`). When set, the document is accepted only when `recommendedOutcome` is
`Accept` **and** every configured check has `result=Pass`. The checks are looked up in the response `checks` tree, which has multiple levels: the 1st level
is a "group"/"category" (e.g. `ExtractedDataCheck`, `VisualCheck`), the 2nd level are the actual checks (e.g. `DataIntegrityCheck`, `GenerativeAiCheck`) -
these are the ones matched against `requiredChecks` - and the 3rd level or more are sub-checks with too much granularity, which are ignored. A configured
check missing from the response is treated the same as a failed check. See the list of available
[Document Checks](https://developers.wultra.com/products/identity-verification/document-verification#document-checks).


#### Mobile SDK license

The mobile SDK uses the Microblink SDK to capture document images. The SDK requires a license key, which is stored in the Onboarding server configuration for each mobile platform.
The license key is sent in the response body of `POST /api/identity/document/init-sdk` as the `license-key` attribute.
The request body should contain following attributes:
 - `platform` - mobile platform identifier for which the key should be returned. Together with `origin` it forms a composite key for obtaining `license-key`. This is a free-form, case-sensitive identifier and it must exactly match the configured `enrollment-server-onboarding.document-verification.microblink.mobile-sdk-configs[*].platform` value (for example, commonly `ios` or `android`).
 - `origin` - Microblink Bundle ID / Application ID. Together with `platform` it forms a composite key for obtaining `license-key`.

If any of these attributes are missing or there is no config for given combination then license key is not returned in response body.


#### Client evaluation score

Score for client evaluation is calculated based on the value of `certaintyLevel` attribute from the response body.
- `Low` -> 1
- `Medium` -> 5
- `High` -> 10
- `Unknown`, `NotPerformed`, and any other value -> 0


#### Request configuration

The request body contains the following parameters, which control verification and data returned in the response body:
- `useCase` - simple, user-friendly high-level configuration that defines default verification behavior based on key requirements, while still allowing overrides by `options` if needed. See the [useCase description](https://docs.microblink.com/verify/core-concepts/use-case).
- `options` - advanced configuration settings that provide fine-grained control over verification behavior and processing details, typically used only when specific requirements go beyond the simple, user-friendly `useCase` defaults. See the [options description](https://docs.microblink.com/verify/core-concepts/options).

Use configuration property `enrollment-server-onboarding.document-verification.microblink.request-options.*` or `enrollment-server-onboarding.document-verification.microblink.request-use-case.*` to configure these parameters.

For example, to set `options.photocopyMatchLevel` to `Level5`, use this configuration:

```properties
enrollment-server-onboarding.document-verification.microblink.request-options.photocopy-match-level=Level5
```

By default, `useCase.manualReviewStrategy` is set to `Never`, so that `verification.recommendedOutcome` never contains `ManuallyReview`, as manual review is not supported.
See the [manual review strategy](https://docs.microblink.com/verify/configuration#manual-review-strategy) for details.

See [options model](https://docs.microblink.com/verify/api/ref/v2#model/DocumentVerificationProcessingOptions) and [useCase model](https://docs.microblink.com/verify/api/ref/v2#model/DocumentVerificationUseCaseOptions) for the full list of properties and their values.


### ReadID

ReadID (Signicat) is used for NFC document verification. Configure two ReadID applications in OAuth mode:

- **Server application** with the `VIEWER` and `MANAGER` roles, its access key in `serverAccessKey`.
- **SDK application** with the `SUBMITTER` role only, its access key in `sdkAccessKey`.

The access keys are never sent to the mobile app. They are only exchanged for OAuth access tokens (about 7 days of validity):

| Token  | Used by                                   | Handling                                                                                               |
|:-------|:------------------------------------------|:-------------------------------------------------------------------------------------------------------|
| Server | Backend (read and delete ReadID sessions) | Cached and renewed one day before its expiry, never returned to clients.                               |
| SDK    | Mobile app (`init-sdk`), session finish   | Cached and renewed one day before its expiry. The same token is returned to all clients in `init-sdk`. |

The `init-sdk` response contains `readid-access-token`, `readid-access-token-expires-in` (remaining lifetime in seconds),
`readid-base-url` (`sdkBaseUrl`, derived from `restClientConfig.baseUrl` when not set) and `readid-opaque-id` (the process ID).

<!-- begin box warning -->
The server does not verify the roles of the ReadID applications. If the SDK application has the `VIEWER` or `MANAGER` role,
every mobile app receives a token that can read or delete ReadID sessions. Verify the roles in the ReadID configuration of each environment.
<!-- end -->

The application fails to start when either access key is missing or both are equal, when `restClientConfig.baseUrl`
or `sdkBaseUrl` is not an `https` URL with a host, or when `restClientConfig.acceptInvalidSslCertificate` or
`restClientConfig.followRedirectEnabled` is enabled.


#### Session Evaluation

The finished ReadID session is evaluated before its chip data is accepted. All checks are executed and every failure is reported
with one of the following codes (only codes are stored, never values):

| Code                            | Check                                                                                                                                                       |
|:--------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `SESSION_NOT_FINISHED`          | The session is not `DONE`. The evaluation can be repeated later, other checks are not reported.                                                             |
| `SESSION_ID_MISMATCH`           | The session ID differs from the requested one. Such a session is not stored, even when it is not finished.                                                  |
| `OPAQUE_ID_MISMATCH`            | The session opaque ID differs from the process ID. Such a session belongs to another process and its data is not stored, even when it is not finished.      |
| `SESSION_TOO_OLD`               | The session is older than the maximum session age.                                                                                                          |
| `INVALID_SESSION_DATE`          | The creation date is missing, invalid or more than 2 minutes in the future.                                                                                 |
| `UNSUPPORTED_SESSION`           | The session is not a `STANDARD` session with ICAO MRTD chip content.                                                                                        |
| `PASSIVE_AUTHENTICATION_FAILED` | Chip verification, hash table, document signer or certificate chain did not succeed, or a read data group (DG1 and DG2 are mandatory) has no matching hash. |
| `CLONE_DETECTION_FAILED`        | Chip clone detection did not succeed, a verification step failed, or active authentication (AA) did not succeed.                                            |
| `INVALID_SESSION_DATA`          | The active authentication challenge (8-64 bytes, base64) or response, or the chip authentication key ID or encrypted response is missing or invalid.        |
| `DOCUMENT_TYPE_MISMATCH`        | The document code (`P` passport, `I` ID card) differs from the requested document type.                                                                     |
| `UNSUPPORTED_DOCUMENT`          | The document code is not supported (for example visa). Codes `A` and `C` are accepted as ID cards only when configured as additional ID card codes.         |
| `DOCUMENT_EXPIRED`              | The document has expired.                                                                                                                                   |
| `DOCUMENT_EXPIRY_INVALID`       | The expiry date is missing or invalid.                                                                                                                      |
| `ISSUING_COUNTRY_DENIED`        | The issuing country is missing or denied.                                                                                                                   |
| `FACE_IMAGE_MISSING`            | The chip does not contain a face image, or the first face image has no MIME type, size or SHA-256 sum.                                                      |

Unknown or missing values never pass a check. Clone detection `NOT_AVAILABLE` is rejected on purpose. Document signer and certificate chain verification is the result reported by ReadID, the evaluator does not verify certificates itself.
Chip authentication (EAC-CA) can replace active authentication only when explicitly enabled, because the ReadID verifier does not verify it explicitly.
The active authentication challenge is generated by the ReadID SDK, not by the server. The server checks only its format and relies on ReadID verifying
the chip response against it, so the freshness of the challenge is not verified. The session is bound to the onboarding process by the opaque ID and the maximum session age.
Documents without an expiry date (unlimited validity) are rejected with `DOCUMENT_EXPIRY_INVALID`.

The extracted data is taken from the chip. Name, personal number and place of birth from DG11 and issue date and authority from DG12 are used
only when the data group is read and its hash matches, otherwise the name comes from the MRZ (upper case, transliterated, possibly truncated)
and the other values are empty. Country codes are normalized from ICAO 9303 to ISO 3166-1 alpha-3 (for example `D` to `DEU`, British `GB*` variants to `GBR`, `RKS` to `XKX`, the erroneous `BAH` to `BHS` and `ZIM` to `ZWE`).
The stored result contains only pseudonymous values (session ID, verification statuses, hash match flags, document code, issuing country and the failure codes).


#### Document Submit

The mobile app submits exactly one document with the ReadID session ID (`providerSessionId`) instead of document images. The server then:

1. Finishes the session with the SDK token and reads it with the server token. A session still `BUSY` is read repeatedly with increasing delays
   for at most `sessionFinishTimeout`, the submit request waits for that time.
2. Evaluates the session (see above). Only an accepted session continues.
3. Downloads the first chip face image (DG2) as JPEG and checks that it can be decoded (`FACE_IMAGE_UNSUPPORTED_FORMAT`) and that its size matches the session (`FACE_IMAGE_MISMATCH`).
4. Stores the pseudonymous result, the extracted data and the face image for the presence check.
5. After the submit is committed, deletes the evaluated session (accepted or rejected) in ReadID with the server token, unless `deleteSessionEnabled` is `false`.
   The deletion is best effort: a failure is logged and does not change the result. Sessions with the `FAILED` outcome are kept, so that they can be submitted again,
   and sessions of another onboarding process (`OPAQUE_ID_MISMATCH`, `SESSION_ID_MISMATCH`) are never deleted.

| Outcome    | Code                                                                                                                                                                 |
|:-----------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `REJECTED` | Evaluation codes and `PROVIDER_SESSION_REQUIRED`, `SESSION_NOT_FOUND`, `FACE_IMAGE_UNSUPPORTED_FORMAT`, `FACE_IMAGE_MISMATCH`. Reject reason `Rejected by provider`. |
| `FAILED`   | `READID_UNAVAILABLE`, `READID_SESSION_BUSY`, `READID_INVALID_RESPONSE` or `SESSION_NOT_FINISHED`, see below. The session can be submitted again.                     |

The `FAILED` codes are logged and audited as `detail` of the message `Document verification failed for user: {userId}, detail: {detail}`, see [Audit](./Audit.md).
The events report the generic `errorDetail` `documentVerificationFailed`.

The final document verification does not call ReadID. When `extractedDataCheckEnabled` is set, names and date of birth of all documents must match.
If more than one document is verified and the extracted data of any of them is missing, the verification is rejected.
Names are compared in upper case without diacritics or with ICAO 9303 transliteration (for example `Ä` as `AE`), ignoring non-letters.
Given names also match when none of the documents has any (a person with a surname only).
A name taken from the MRZ (not from DG11) that fills the whole MRZ name field may be truncated, so its last component (given names, or the surname without given names) matches as a prefix.


#### Process Configuration

- Configure documents with a single side (`sideCount` 1) and do not use `DRIVING_LICENSE`, ReadID reads only passports and ID cards.
- Require one document only, or keep the extracted data cross-check enabled for more documents.
- Use iProov as the presence check provider, it compares the selfie with the chip face image, enrolled with the iProov image source `eid`. Enable `enrollment-server-onboarding.presence-check.cleanupEnabled`.
- The stored data are deleted together with other personal data, see `enrollment-server-onboarding.identity-verification.data-retention`.
  ReadID sessions are deleted after the document submit (see above), the document cleanup does not call ReadID. Sessions not deleted by the server
  (failed submits, sessions never submitted, deletion failures or disabled deletion) remain in ReadID until its session retention expires, keep it short.
- For re-KYC, set `enrollment-server-onboarding.client-evaluation.include-extracted-data=true` to send the chip data to the client evaluation.

<!-- begin box warning -->
The chip face image (DG2) is biometric data (GDPR Art. 9). It is downloaded from ReadID, stored in the onboarding database until the retention cleanup
and sent to the presence check provider for the face comparison. Depending on the configuration, it is also passed on with the onboarding events,
to the client evaluation and to the User Data Store. Make sure the processing is covered by a legal basis and set the retention
(`enrollment-server-onboarding.identity-verification.data-retention` and the ReadID session retention) accordingly.
Keep `deniedIssuingCountries` empty only in test environments.
<!-- end -->


## Presence Check

The document verification process is currently supported for following providers:
- [iProov](https://www.iproov.com/) - use value `iproov` in configuration
- [Innovatrics](https://www.innovatrics.com/) - use value `innovatrics` in configuration
- Mock - useful for simple testing and local runs - use value `mock` in configuration

### iProov

There are a few needed configuration changes to bring a successful integration. All the following configuration tuning
has to be requested from the iProov's [support team](https://iproov.freshdesk.com/support/login) on a per-service basis:
- presence check image
    - an accepted person image from finished and successful presence check process
    - requires enabling of the `frame` response feature for [/api/v2/claim/verify/validate](https://secure.iproov.me/docs.html#operation/userVerifyValidate)
- failure reason
    - a more detailed description of the presence check failure
    - requires enabling of the `reason` response feature for [/api/v2/claim/verify/validate](https://secure.iproov.me/docs.html#operation/userVerifyValidate)

Liveness detection is a fundamental capability that helps determine whether you’re interacting with a real person.
There are two assurance types available:

- `liveness` - Express Liveness verifies it’s a real person in front of a camera, not a bad actor attempting to spoof the system. Individuals simply align their face in the oval on the screen for a near-instant face capture.
- `genuine_presence` - Dynamic Liveness verifies it’s a real person and they’re authenticating in real time, delivering the highest level of identity assurance and mission-critical deepfake defense.

See [configuration properties](./Configuration-Properties.md#iproov-configuration).

The trusted photo from the document verification is enrolled with the iProov image source `eid` (chip photo) when the document verification provider is `readid`, otherwise with `oid`.
