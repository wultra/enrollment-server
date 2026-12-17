# Migration from 2.2.x to 2.3.0

This guide contains instructions for migration from PowerAuth Enrollment Onboarding Server version `2.2.x` to version `2.3.0`.


## Configuration


### Microblink Required Checks

A new property `enrollment-server-onboarding.document-verification.microblink.requiredChecks` has been added to the configuration
(environment variable `ENROLLMENT_SERVER_ONBOARDING_MICROBLINK_REQUIRED_CHECKS`).
When set, it lists the 2nd level check names (from the Microblink response `checks` tree) that must all have `result=Pass`,
in addition to `verification.recommendedOutcome=Accept`, for the document to be considered accepted.

The property is optional and empty by default, so existing deployments are unaffected unless the property is explicitly configured.

See [Configuration Properties](./Configuration-Properties.md) and [Configuration of Verification Providers](./Configuration-Verification-Providers.md) for details.


### iProov Risk Profile

The property `enrollment-server-onboarding.presence-check.iproov.riskProfile` (environment variable `ENROLLMENT_SERVER_ONBOARDING_IPROOV_RISK_PROFILE`) was removed,
because the iProov API definition no longer contains the `risk_profile` attribute. The value is not sent to iProov anymore, remove the property from your configuration.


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


### iProov Reject Reasons and Details

The iProov `rejectReason` of the `PRESENCE_CHECK_FINISHED` event is now always `Rejected by provider`. The original iProov messages
(for example `Sorry, ambiguous outcome`) are no longer provided, so **integrations parsing the `rejectReason` need to be adjusted**.

The `presenceCheck.presenceCheckResult` object of the event contains a new `details` array of items with `type` (`fail_categories`, `feedback_codes` or `signals`), `code` and `message`; only the failed signals are listed.
The attribute is `null` for the other providers and statuses. See [Events](./Events.md) for the structure.

The audit message `Got presence check result` of the `presenceCheckProvider` type contains the new `details` parameter with the same list, see [Audit](./Audit.md).

The iProov `/validate` response body is no longer written to logs, exceptions nor stored in `errorDetail` of a failed presence check.


## Dependency Updates


### Docker Base Image

The Docker images are based on the updated Wultra base images `jre-semeru-25-liquibase-4_10` and `jre-semeru-25_9` with glibc security fixes. The new base image sets the JVM DNS cache TTL (`networkaddress.cache.ttl`) to 30 seconds, so DNS changes are picked up within 30 seconds. No action is required.


### JDBC Drivers

The Docker images bundle updated JDBC drivers:

| Database             | Driver                                  | Version |
|----------------------|-----------------------------------------|---------|
| PostgreSQL           | `org.postgresql:postgresql`             | 42.7.15 |
| Microsoft SQL Server | `com.microsoft.sqlserver:mssql-jdbc`    | 13.6.3  |
| Oracle               | `com.oracle.database.jdbc:ojdbc11`      | 23.26.4 |


#### PostgreSQL: `ssl` Connection Property

<!-- begin box warning -->
**Breaking change:** when the JDBC URL does not set `sslmode`, the `ssl` property now accepts only `true`, `false` or an empty value (case-insensitive). Any other value, for example `ssl=1`, `ssl=on`, `ssl=require` or `ssl=verify-full`, makes the connection fail with `Invalid ssl value` (SQLState `08001`). Previously, such values were silently treated as `sslmode=prefer`.
<!-- end -->

If your datasource URL sets `ssl` to any other value, replace it with `sslmode`:

```
jdbc:postgresql://host:5432/db?sslmode=require
```

URLs that already use `sslmode` are not affected.


#### Microsoft SQL Server: Direct Batch Execution

This applies if your JDBC URL sets `prepareMethod=none` or `scopeTempTablesToConnection` (when it selects direct execution); the default `prepexec` is not affected. With direct execution, `executeBatch()` now returns the real update counts instead of `1` for every successful entry, failures are reported as `BatchUpdateException` and batch entries returning a result set are rejected. Verify your batch operations if you use this setting.


#### Microsoft SQL Server: `setObject` Parameter Length

When the `setObject` method is called with an explicit parameter length and the value is longer than that length, the driver now throws an exception instead of silently truncating the data. If you have custom code or extensions that rely on the implicit truncation, specify a length that is large enough for the actual value.

