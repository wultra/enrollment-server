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
ENROLLMENTSERVERONBOARDING_DOCUMENTVERIFICATION_MICROBLINK_DEFAULTHEADERS_0_NAME=Microblink-Verify-Version
ENROLLMENTSERVERONBOARDING_DOCUMENTVERIFICATION_MICROBLINK_DEFAULTHEADERS_0_VALUE=4000.5
```

Dashes in the property prefix are removed in the environment variable name (`enrollment-server-onboarding` becomes `ENROLLMENTSERVERONBOARDING`).
Use the next index (`_1_`) for each additional header.
