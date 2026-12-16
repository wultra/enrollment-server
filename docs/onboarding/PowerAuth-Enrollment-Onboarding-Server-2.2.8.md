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

The same configuration using an environment variable:

```shell
ENROLLMENT_SERVER_ONBOARDING_DOCUMENT_VERIFICATION_MICROBLINK_DEFAULTHEADERS_MICROBLINK-VERIFY-VERSION=4000.5
```

The hyphens in the header name must be kept in the variable name, so it cannot be set with a shell `export`, but it works in container environments such as Docker or Kubernetes.
Header names are case-insensitive, so the lowercase header name resulting from the environment variable is valid.

The `Accept: application/json` header is still sent with every request.
