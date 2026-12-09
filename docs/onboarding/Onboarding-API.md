# Onboarding API
<!-- template api -->

Onboarding Server provides a RESTful API that allows to control specific parts of the onboarding process. Usage of the API is optional and depends on the system configuration.

<!-- begin remove -->
- `POST` [/api/private/client/evaluate](#anchor) - Client Evaluation
- `POST` [/api/private/client/approve](#anchor) - Onboarding Approval
<!-- end -->

## Error Handling

Onboarding Server uses following format for error response body, accompanied by an appropriate HTTP status code. Besides the HTTP error codes that application server may return regardless of server application (such as 404 when resource is not found or 503 when server is down), following ERROR codes may be returned:

| Error Code         | HTTP Code | Description                                                |
|:-------------------|:----------|:-----------------------------------------------------------|
| ERROR_GENERIC      | 400       | Issue with a request format or issue of the business logic |
| ERROR_UNAUTHORIZED | 401       | Unauthorized request                                       |

All error responses that are produced by the Onboarding Server have the following body:

```json
{
  "status": "ERROR",
  "responseObject": {
    "code": "ERROR_GENERIC",
    "message": "An error message"
  }
}
```

##  API Endpoints

<!-- begin api POST /api/private/client/evaluate -->
###  Client Evaluation

If configured, the system waits for the event from an external system to continue with "client evaluation" phase. Use the endpoint bellow to proceed.

<!-- begin remove -->
<table>
    <tr>
        <td>Method</td>
        <td><code>POST</code></td>
    </tr>
    <tr>
        <td>Resource URI</td>
        <td><code>/api/private/client/evaluate</code></td>
    </tr>
</table>
<!-- end -->

#### Request

- Headers:
    - `Content-Type: application/json`
    - `X-PowerAuth-Authorization: ...`

```json
{
  "processId": "String",
  "userId": "String",
  "identityVerificationId": "String",
  "evaluationResult": "String",
  "evaluationResultReason": "String"
}
```

##### Request Params

| Attribute                | Type     | Description                                                                                              |
|:-------------------------|:---------|:---------------------------------------------------------------------------------------------------------|
| `processId`              | `String` | ID of an onboarding process.                                                                             |
| `userId`                 | `String` | ID of a user stored on onboarding process.                                                               |
| `identityVerificationId` | `String` | ID of the identity verification subprocess.                                                              |
| `evaluationResult`       | `String` | The evaluation outcome OK, NOK, or WAIT. Process should either continue (OK), fail/reset (NOK), or wait. |
| `evaluationResultReason` | `String` | The reason is used when result is NOK to disclose the reason of rejection.                               |

#### Response 200

```json
{
  "result": "String",
  "resultReason": null
}
```

##### Response  Params

| Attribute      | Type     | Description                                                                                                                                     |
|:---------------|:---------|:------------------------------------------------------------------------------------------------------------------------------------------------|
| `result`       | `String` | The transition outcome OK, NOK. Depends on the transition to the next phase was successful.                                                     |
| `resultReason` | `String` | The reason is used when result is NOK to disclose the reason of failed process (for example user started new identity verification subprocess). |
<!-- end -->

<!-- begin api POST /api/private/client/approve -->
### Onboarding Approval

If configured, the system waits for the event from an external system to continue with "onboarding approval" phase. Use the endpoint below to proceed.

<!-- begin remove -->
<table>
    <tr>
        <td>Method</td>
        <td><code>POST</code></td>
    </tr>
    <tr>
        <td>Resource URI</td>
        <td><code>/api/private/client/approve</code></td>
    </tr>
</table>
<!-- end -->

#### Request

- Headers:
    - `Content-Type: application/json`
    - `X-PowerAuth-Authorization: ...`

```json
{
  "processId": "String",
  "userId": "String",
  "identityVerificationId": "String",
  "approvalResult": "String",
  "approvalResultReason": "String"
}
```

##### Request Params

| Attribute                | Type     | Description                                                                                            |
|:-------------------------|:---------|:-------------------------------------------------------------------------------------------------------|
| `processId`              | `String` | ID of an onboarding process.                                                                           |
| `userId`                 | `String` | ID of a user stored on onboarding process.                                                             |
| `identityVerificationId` | `String` | ID of the identity verification subprocess.                                                            |
| `approvalResult`         | `String` | The approval outcome OK, NOK, or WAIT. Process should either continue (OK), fail/reset (NOK), or wait. |
| `approvalResultReason`   | `String` | The reason is used when result is NOK to disclose the reason of rejection.                             |

#### Response 200

```json
{
  "result": "String",
  "resultReason": null
}
```

##### Response  Params

| Attribute      | Type     | Description                                                                                                                                     |
|:---------------|:---------|:------------------------------------------------------------------------------------------------------------------------------------------------|
| `result`       | `String` | The transition outcome OK, NOK. Depends on the transition to the next phase was successful.                                                     |
| `resultReason` | `String` | The reason is used when result is NOK to disclose the reason of failed process (for example user started new identity verification subprocess). |
<!-- end -->

## Mobile API Endpoints


### Document Verification by Provider SDK

Providers with `DocumentVerificationProvider.supportsProviderSession()` verify documents uploaded by the mobile SDK directly to the provider. Currently only the mock provider supports it, the ReadID NFC support is not implemented yet and `/api/identity/document/verify` returns `400` for ReadID.

- `POST` `/api/identity/document/verify` - encrypted in the activation scope and signed with the possession factor, same as `/api/v2/identity/document/submit`

```json
{
  "requestObject": {
    "processId": "c3c6a4f4-9c53-4f4b-bc89-0c6c8e4dfb4a",
    "type": "ID_CARD",
    "providerSessionId": "0b5b3c1e-7d0a-4d6e-9c25-2f4e8a1b6d33",
    "country": "CZE"
  }
}
```

| Attribute           | Type     | Description                                                          |
|:--------------------|:---------|:---------------------------------------------------------------------|
| `processId`         | `String` | Onboarding process ID, required.                                     |
| `type`              | `String` | `ID_CARD` or `PASSPORT`, required (`DRIVING_LICENSE` is not supported, it has no NFC chip). |
| `providerSessionId` | `String` | SDK upload session, required, max. 128 characters `[A-Za-z0-9-]`.    |
| `country`           | `String` | ISO 3166-1 alpha-3 country code, optional.                           |

The response is empty, the result is available in `/api/identity/document/status` (without `filename`).
Errors: `400` for an invalid request, wrong process or phase, unsupported type or a provider without session support; `429` when the upload limit is reached.

Mobile application flow:

1. Call `/api/identity/init`, then `/api/identity/document/init-sdk` (document upload phase only, once per identity verification) and configure the SDK.
2. Run the SDK flow (e.g. MRZ and NFC reading), call `/api/identity/document/verify`, then `/api/identity/document/status`; the last document of the type is the result:
   - `ACCEPTED` - continue with the presence check,
   - `FAILED` - call verify again with the same session ID (at most twice), then repeat the SDK flow,
   - `REJECTED` - repeat the SDK flow.
3. On `400` (phase) or `429` check `/api/identity/status`; after a reset start with `/api/identity/init`.
