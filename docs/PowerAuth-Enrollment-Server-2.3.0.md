# Migration from 2.2.x to 2.3.0

This guide contains instructions for migration from PowerAuth Enrollment Server version `2.2.x` to version `2.3.0`.

No database changes are required.


## PowerAuth Server

When claiming an operation (`/operation/detail/claim`), Enrollment Server now sends the ID of the authenticated activation in `OperationClaimRequest.activationId`.

PowerAuth Server `2.3.0` or newer validates the claim against this specific activation: it must be `ACTIVE`, owned by the user, belong to an operation application, and match the operation `activationId` and `activationFlag`. A claim from an unsuitable activation is rejected early.

Upgrade PowerAuth Server to `2.3.0` together with Enrollment Server to get this validation. An older PowerAuth Server does not know the new field, so the claim is processed as before, without the activation-specific validation. The operation approval still rejects activations without the required flag.
