# Migration from 2.3.x to 2.4.0

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.3.x` to version `2.4.0`.


## Configuration


### ReadID Document Verification Provider

A new optional NFC document verification provider ReadID is enabled by `enrollment-server-onboarding.document-verification.provider=readid`,
see [ReadID](./Configuration-Verification-Providers.md#readid). It requires the properties `enrollment-server-onboarding.document-verification.readid.restClientConfig.baseUrl`,
`serverAccessKey` and `sdkAccessKey`, the property `sdkBaseUrl` is optional. Switch the provider only when no onboarding process is
in the `VERIFICATION_IN_PROGRESS` state. When using the ReadID provider, the operator must configure the onboarding process
with `sideCount: 1` and without `DRIVING_LICENSE`, this is not enforced by the server.
