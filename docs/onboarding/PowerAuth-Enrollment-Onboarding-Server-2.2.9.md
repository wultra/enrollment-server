# Migration from 2.2.8 to 2.2.9

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.2.8` to version `2.2.9`.


## Configuration

### Microblink Custom HTTP Headers

The property `enrollment-server-onboarding.document-verification.microblink.default-headers.*` introduced in version `2.2.8` was changed from a map to a list of name / value pairs.
The header name could not be used in an environment variable name in some environments, for example in Azure App Service, which does not allow hyphens in setting names.

Replace the previous configuration:

```properties
enrollment-server-onboarding.document-verification.microblink.default-headers.Microblink-Verify-Version=4000.5
```

with:

```properties
enrollment-server-onboarding.document-verification.microblink.default-headers[0].name=Microblink-Verify-Version
enrollment-server-onboarding.document-verification.microblink.default-headers[0].value=4000.5
```

The same configuration using environment variables:

```shell
ENROLLMENT_SERVER_ONBOARDING_DOCUMENT_VERIFICATION_MICROBLINK_DEFAULT_HEADERS_0_NAME=Microblink-Verify-Version
ENROLLMENT_SERVER_ONBOARDING_DOCUMENT_VERIFICATION_MICROBLINK_DEFAULT_HEADERS_0_VALUE=4000.5
```

The header name is stored in the variable value, so no hyphens are needed in the variable name (Azure App Service allows only letters, numbers, periods and underscores).
Use the next index (`_1_`) for each additional header.
