# Migration from 2.2.x to 2.3.0

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.2.x` to version `2.3.0`.


## Configuration


### Microblink Required Checks

A new property `enrollment-server-onboarding.document-verification.microblink.requiredChecks` has been added to the configuration.
When set, it lists the 2nd level check names (from the Microblink response `checks` tree) that must all have `result=Pass`,
in addition to `verification.recommendedOutcome=Accept`, for the document to be considered accepted.

The property is optional and empty by default, so existing deployments are unaffected unless the property is explicitly configured.

See [Configuration Properties](./Configuration-Properties.md) and [Configuration of Verification Providers](./Configuration-Verification-Providers.md) for details.


### ReadID Document Verification Provider

A new optional document verification provider ReadID (Signicat) for NFC document verification has been added.
It is enabled by setting `enrollment-server-onboarding.document-verification.provider=readid` and configuring
the `enrollment-server-onboarding.document-verification.readid.*` properties, in particular `restClientConfig.baseUrl`,
`serverAccessKey` and `sdkAccessKey`. Existing deployments are unaffected.

Switch the document verification provider only when no onboarding process is in the `VERIFICATION_IN_PROGRESS` state.
Documents of the previous provider which are still being verified are not verified by the new provider.

The process configuration for ReadID must use `sideCount: 1` for document types and must not contain `DRIVING_LICENSE`.

See [Configuration Properties](./Configuration-Properties.md) and [Configuration of Verification Providers](./Configuration-Verification-Providers.md#readid) for details.


## Events


### Reject Reasons

The Microblink `rejectReason` values were simplified:

| Value                                                                   | Meaning                                                            |
|:------------------------------------------------------------------------|:-------------------------------------------------------------------|
| `Rejected by provider`                                                  | Microblink `verification.recommendedOutcome` is not `Accept`.      |
| `Rejected by internal configuration`                                    | Rejected because of `requiredChecks` or similar internal settings. |
| `Some documents in the set were rejected by the provider`               | Final verification, some documents rejected by the provider.       |
| `Some documents in the set were rejected by the internal configuration` | Final verification, some documents rejected by internal settings.  |

The document type mismatch is now detected when the document is submitted, i.e. in the `DOCUMENT_VERIFICATION_FINISHED` event.


### Details

The `documentVerificationResult` of the `DOCUMENT_VERIFICATION_FINISHED` event and each document of the client evaluation request contain a new `details` array
with `type` (`provider` or `internal`), `code` (check name) and `message`. The client evaluation request contains `provider` details only.
The change is additive.
