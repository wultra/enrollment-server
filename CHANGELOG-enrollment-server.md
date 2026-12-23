# Changelog

All notable changes to the **Enrollment Server** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]


## [2.3.0] - 2026-12-23

### Changed

- Sent the activation ID of the authenticated activation when claiming an operation [(#2008)](https://github.com/wultra/enrollment-server/issues/2008)
- Updated the Docker base images to `jre-semeru-25-liquibase-4_10` and `jre-semeru-25_9` with glibc security fixes and the JVM DNS cache TTL set to 30 seconds
- Updated the JDBC drivers bundled in the Docker images: PostgreSQL 42.7.15, Microsoft SQL Server 13.6.3 and Oracle 23.26.4; the PostgreSQL `ssl` property now accepts only `true`, `false` or an empty value, see the migration guide


### Fixed

- Fixed the build time in `/actuator/info` showing `1980-02-01` when built with Maven 3.10 or newer [(#1971)](https://github.com/wultra/enrollment-server/issues/1971)
- Fixed `QR_SCAN` pre-approval screens in `preApprovalScreens` not being suppressed when proximity check is disabled [(#1939)](https://github.com/wultra/enrollment-server/issues/1939)


## [2.2.5] - 2026-10-01

### Fixed

- Fixed default logging silently dropping `kv()` structured log data [(#1909)](https://github.com/wultra/enrollment-server/issues/1909)


## [2.2.0] - 2026-07-21

### Changed

- Upgraded Docker base image to OpenJDK 25 [(#1804)](https://github.com/wultra/enrollment-server/issues/1804)
- Switched Docker images to use Wultra base image [(#1841)](https://github.com/wultra/enrollment-server/issues/1841)
- Use `StructuredLogging` instead of `StructuredArguments` directly [(#1795)](https://github.com/wultra/enrollment-server/issues/1795)
- Improved structured log quality [(#1773)](https://github.com/wultra/enrollment-server/issues/1773)
- Migrated to Spring Boot 4 and Jackson 3 [(#1775)](https://github.com/wultra/enrollment-server/issues/1775)
- Consolidated changelogs to strict Keep a Changelog 1.1.0 [(#1811)](https://github.com/wultra/enrollment-server/issues/1811)


### Removed

- Removed `Serializable` from JPA entities [(#1425)](https://github.com/wultra/enrollment-server/issues/1425)


### Fixed

- Fixed create-schema SQL scripts missing migration steps [(#1828)](https://github.com/wultra/enrollment-server/issues/1828)
- Fixed `Hash#sha256` throwing `CryptoProviderException` [(#1756)](https://github.com/wultra/enrollment-server/issues/1756)
- Configured annotationProcessorPaths for Lombok in maven-compiler-plugin [(#1781)](https://github.com/wultra/enrollment-server/issues/1781)
- Populated message field for structured (kv) log calls [(#1819)](https://github.com/wultra/enrollment-server/issues/1819)

[unreleased]: https://github.com/wultra/enrollment-server/compare/2.3.0...HEAD
[2.3.0]: https://github.com/wultra/enrollment-server/compare/2.2.7...2.3.0
[2.2.5]: https://github.com/wultra/enrollment-server/compare/2.2.4...2.2.5
[2.2.0]: https://github.com/wultra/enrollment-server/compare/2.1.1...2.2.0
