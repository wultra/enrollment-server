# Migration from 2.2.x to 2.2.8

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.2.x` to version `2.2.8`.


## Configuration

### Microblink Custom HTTP Headers

Microblink introduced a backward-incompatible change of the Verify API, see [Microblink API versioning](https://docs.microblink.com/verify/api#versioning).
The required API version is sent in the `Microblink-Verify-Version` request header.

Custom HTTP headers can now be configured using the new property `enrollment-server-onboarding.document-verification.microblink.default-headers.*`:

```properties
enrollment-server-onboarding.document-verification.microblink.default-headers.Microblink-Verify-Version=4000.5
```

The `Accept: application/json` header is still sent with every request.
