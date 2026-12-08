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

ReadID (Signicat) is used for NFC document verification. The mobile app reads the chip of the travel document using the ReadID mobile SDK
and submits the session directly to ReadID. The onboarding server then works with the ReadID session on the server side.

#### ReadID applications

Two separate ReadID applications must be configured in the ReadID portal, both in OAuth mode:

- **Server application** with the `VIEWER` and `MANAGER` roles. Its access key is configured in `serverAccessKey`
  and is used only to obtain the server token for reading and managing sessions.
- **SDK application** with the `SUBMITTER` role only. Its access key is configured in `sdkAccessKey` and is used only
  to obtain the short-lived SDK token returned to the mobile app.

The access keys are exchanged for OAuth access tokens via `POST /oauth/token`. Server tokens are cached and renewed
when less than 1 day of their lifetime remains (ReadID tokens are valid for 7 days); a new SDK token is requested for each `POST /api/identity/document/init-sdk` call.

The `init-sdk` response contains the following attributes:

- `readid-access-token` - SDK token for the ReadID mobile SDK,
- `readid-access-token-expires-in` - lifetime of the SDK token in seconds,
- `readid-base-url` - base URL for the ReadID mobile SDK (`sdkBaseUrl`, by default `{baseUrl}/odata/v1/ODataServlet/`),
- `readid-opaque-id` - onboarding process ID to be set as the opaque ID of the ReadID session.

Before an SDK token is returned, the server verifies with a newly issued SDK token that the SDK token can neither read
nor delete session data. Both probes must be denied with HTTP `403`. If the check fails, no token is returned and
an error with `action=checkSdkTokenRole` is logged. The error message distinguishes two cases:

- a probe proved that the SDK token has a role (HTTP `2xx` or `4xx` other than `401`, `403`, `408`, `429`), review
  the roles of the SDK application,
- the role could not be verified because ReadID did not answer as expected or is unavailable (I/O error, timeout,
  HTTP `401` after a token refresh, `408`, `429`, `5xx`), check the availability of ReadID.

A successful check is cached for one hour.

<!-- begin box warning -->
Before go-live, verify in each environment that ReadID denies the SDK token with HTTP `403`. If ReadID responds with
HTTP `401` to a valid SDK token without a reading or managing role, the check always fails and no SDK can be
initialized. The logged error then states that the role could not be verified.
<!-- end -->

The DELETE probe uses a random session ID, so it never deletes an existing session.

#### Startup checks

The application fails to start when:

- `serverAccessKey` or `sdkAccessKey` is missing, or both keys are equal,
- `restClientConfig.baseUrl` or `sdkBaseUrl` does not use `https`,
- `restClientConfig.acceptInvalidSslCertificate` or `restClientConfig.followRedirectEnabled` is enabled.

#### Recommendations

- Enable the iProov presence check; the face match against the chip photo is the only control against a stolen or borrowed genuine document.
- Keep `deniedIssuingCountries` non-empty. Use the country in the process configuration as the allow-list; `deniedIssuingCountries` is only a safety net.
- Use the production ReadID host in production and keep `deleteSessionEnabled` on.

#### ReadID portal and deployment requirements

- Both applications in OAuth mode, the SDK application with the `SUBMITTER` role only.
- No iProov, Onfido or Veriff orchestration and no webhook on the SDK application, otherwise the session finish may stay `BUSY` for a long time.
- Short session expiry on the account or application (e.g. 1 to 7 days).
- "Echo document on post" and VIZ upload disabled unless needed.
- A server-side proxy, if used, must be CONNECT-only without TLS interception.

<!-- begin box warning -->
Never enable the `TRACE` log level for `DefaultRestClient`. The wiretap logging writes access tokens and response bodies to the log.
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
