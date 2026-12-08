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

A new optional NFC document verification provider ReadID is enabled by `enrollment-server-onboarding.document-verification.provider=readid`,
see [ReadID](./Configuration-Verification-Providers.md#readid). It requires the properties `enrollment-server-onboarding.document-verification.readid.restClientConfig.baseUrl`,
`serverAccessKey` and `sdkAccessKey`, the property `sdkBaseUrl` is optional. Switch the provider only when no onboarding process is
in the `VERIFICATION_IN_PROGRESS` state. When using the ReadID provider, the operator must configure the onboarding process
with `sideCount: 1` and without `DRIVING_LICENSE`, this is not enforced by the server.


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
