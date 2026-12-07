# Migration from 2.2.x to 2.3.0

This guide contains instructions for migration from PowerAuth Enrollment Server version `2.2.x` to version `2.3.0`.

No database changes are required.


## PowerAuth Server

When claiming an operation (`/operation/detail/claim`), Enrollment Server now sends the ID of the authenticated activation in `OperationClaimRequest.activationId`.

PowerAuth Server `2.3.0` or newer validates the claim against this specific activation: it must be `ACTIVE`, owned by the user, belong to an operation application, and match the operation `activationId` and `activationFlag`. A claim from an unsuitable activation is rejected early.
