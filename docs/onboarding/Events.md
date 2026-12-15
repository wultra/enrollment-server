# Events

This page describes the event types produced by the Enrollment Server Onboarding.

List of event types:
- [DOCUMENT_VERIFICATION_FINISHED](#event-data-for-document_verification_finished)
- [FINAL_DOCUMENT_VERIFICATION_FINISHED](#event-data-for-final_document_verification_finished)
- [PRESENCE_CHECK_FINISHED](#event-data-for-presence_check_finished)
- [PROCESS_FINISHED](#event-data-for-process_finished)


## Structure

This is the generic part of the event, which is common to all event types.

```json
{
    "id": "8f0d649e-a688-4ead-8581-fc2b67e88be4",
    "timestamp": "2026-04-23T14:30:00Z",
    "type": "PROCESS_FINISHED",
    "userId": "40405309-6406-4d6b-b4ef-642e52ac44f4",
    "externalUserId": "629199e8-aa0d-4fc0-911c-089d53e0f608",
    "processId": "8b2dfae4-d955-4d8f-a95b-2d9c5a4b0e26",
    "processType": "onboarding",
    "identityVerificationId": "d3827099-3b6c-4df9-887d-4eac402fc4f9",
    "eventData": {}
}
```

| Attribute                | Type   | Description                                                                                                                                                            |
|:-------------------------|:-------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `id`                     | String | Event ID.                                                                                                                                                              |
| `timestamp`              | String | Timestamp, when the action happened.                                                                                                                                   |
| `type`                   | String | Event type. Currently supported types are `DOCUMENT_VERIFICATION_FINISHED`, `FINAL_DOCUMENT_VERIFICATION_FINISHED`, `PRESENCE_CHECK_FINISHED`, and `PROCESS_FINISHED`. |
| `userId`                 | String | User ID.                                                                                                                                                               |
| `externalUserId`         | String | External User ID. A fixed user ID used for the presence check provider. It is set to `null` at the start of the process and created during the presence check phase.   |
| `processId`              | String | Process ID.                                                                                                                                                            |
| `processType`            | String | Name of the process, e.g. `onboarding`.                                                                                                                                |
| `identityVerificationId` | String | Identity Verification ID. Can be `null` if the event is not related to the identity verification stage.                                                                |
| `eventData`              | Object | Object with structure different for each `type`.                                                                                                                       |


## Event data for different event types
 
Different event types have different structures in `eventData`.


### Event data for DOCUMENT_VERIFICATION_FINISHED

This contains the results from the verification provider. Each document is sent separately.
A two-sided document (e.g. an ID card with front and back side) is sent as a single event.
The event is represented by the side with the worst outcome (`FAILED`, then `REJECTED`, then `ACCEPTED`); the front side is used when both sides have the same outcome.
`documentVerificationResult.images` contain images of both sides.

For example, an ID card where the front is ACCEPTED but the back is REJECTED produces a single REJECTED event.
An ID card where both the front and back are ACCEPTED produces a single ACCEPTED event.

```json
{
    "documentVerification": {
        "documentVerificationId": "String",
        "documentId": "String",
        "status": "String",
        "rejectReason": null,
        "errorDetail": null,
        "provider": "String",
        "score": Number,
        "documentVerificationResult": {
            "type": "String",
            "country": "String",
            "data": {
                "surname": "String",
                "givenNames": "String",
                "dateOfBirth": "String",
                "placeOfBirth": "String",
                "sex": "String",
                "nationality": "String",
                "personalNumber": "String",
                "documentNumber": "String",
                "dateOfIssue": "String",
                "dateOfExpiry": "String",
                "authority": "String"
            },
            "images": [
                {
                    "type": "String",
                    "data": "String"
                }
            ],
            "details" : [
                {
                    "type": "String",
                    "code": "String",
                    "message": "String"
                }
            ],
            "rawData": Object
        }       
    }
}
```

| Attribute                                    | Type   | Description                                                                                                                                                                                                                                             |
|:---------------------------------------------|:-------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `documentVerificationId`                     | String | Document Verification ID.                                                                                                                                                                                                                               |
| `documentId`                                 | String | Document ID.                                                                                                                                                                                                                                            |
| `status`                                     | String | Status of the verification. Supported values are `ACCEPTED`, `REJECTED` and `FAILED`.                                                                                                                                                                   |
| `rejectReason`                               | String | Reject reason in case of `status` is `REJECTED`. Otherwise is `null`. Value details are described under the table.                                                                                                                                      |
| `errorDetail`                                | String | Error detail in case `status` is `FAILED`. Otherwise is `null`.                                                                                                                                                                                         |
| `provider`                                   | String | Name of the configured external biometry provider. For example, `Microblink`.                                                                                                                                                                           |
| `score`                                      | Number | Outcome confidence of the verification check on scale 0-10.                                                                                                                                                                                             |
| `documentVerificationResult`                 | Object | Contains some details about the document and extracted data. Object is present only if `status` is `ACCEPTED` or `REJECTED`. Otherwise it is `null`. Complete response from verification provider can be found in `documentVerificationResult.rawData`. |
| `documentVerificationResult.type`            | String | Document type, eg. `ID_CARD`, `PASSPORT`, `DRIVING_LICENSE`.                                                                                                                                                                                            |
| `documentVerificationResult.country`         | String | Document country in ISO Alpha 3 format, eg. `CZE`.                                                                                                                                                                                                      |
| `documentVerificationResult.data`            | Object | Selected normalized data extracted from the document. See `documentVerificationResult.rawData` for complete results. Date values are in ISO 8601 format `YYYY-MM-DD` (e.g. `2010-01-21`).                                                               |
| `documentVerificationResult.images`          | Array  | Array of images extracted from the document.                                                                                                                                                                                                            |
| `documentVerificationResult.images.type`     | String | Image type, e.g. `FACE`.                                                                                                                                                                                                                                |
| `documentVerificationResult.images.data`     | String | JPEG binary data encoded using `base64`.                                                                                                                                                                                                                |
| `documentVerificationResult.details`         | Array  | Evaluation details. The list of failed checks from provider's response or checks failed based on server configuration.                                                                                                                                  |
| `documentVerificationResult.details.type`    | String | Detail type enum: Is `provider` for checks returned from provider's response or `internal` for checks that didn't pass `requiredChecks` configuration in [Microblink Configuration](./Configuration-Properties.md#microblink-configuration) properties. |
| `documentVerificationResult.details.code`    | String | Detail code contains check name. See the complete list of [Document Checks](https://developers.wultra.com/products/identity-verification/document-verification#document-checks).                                                                        |
| `documentVerificationResult.details.message` | String | `Fail` for provider details. For internal details, the check result: `Fail`, `NotPerformed` or `Unknown`; missing checks also use `Unknown`.                                                                                                            |
| `documentVerificationResult.rawData`         | Object | Complete response from verification provider with verification status, performed checks and extracted data.                                                                                                                                             |

**Reject Reason Format**

Possible values of the `rejectReason` field:

- `Rejected by provider`
- `Rejected by internal configuration`
- `Extracted document type {extractedType} does not match claimed type {claimedType}`, eg. `Extracted document type DRIVING_LICENSE does not match claimed type ID_CARD`

All `extractedType` and `claimedType` values are based on currently supported document types `ID_CARD`, `PASSPORT` and `DRIVING_LICENSE`.


### Event data for FINAL_DOCUMENT_VERIFICATION_FINISHED

This contains the overall document check result for all documents combined.

Bear in mind that even if the individual documents were verified by the verification provider, the overall document check result could still be negative due to the additional checks performed.

Additional checks:
- document crosscheck - the first name, surname and date of birth, in case the user has uploaded multiple documents

```json
{
    "finalDocumentVerification": {
        "documentVerificationId": "String",
        "status": "String",
        "rejectReason": null,
        "errorDetail": null,
        "provider": "String",
        "documentIds": ["String","String"]
    }
}
```

| Attribute                | Type   | Description                                                                                                        |
|:-------------------------|:-------|:-------------------------------------------------------------------------------------------------------------------|
| `documentVerificationId` | String | Document Verification ID of the representative document, see the selection rules below the table.                  |
| `status`                 | String | Status of the verification. Supported values are `ACCEPTED`, `REJECTED` and `FAILED`.                              |
| `rejectReason`           | String | Reject reason in case of `status` is `REJECTED`. Otherwise is `null`. Value details are described under the table. |
| `errorDetail`            | String | Error detail in case of `status` is `FAILED`. Otherwise is `null`.                                                 |
| `provider`               | String | Name of the configured external biometry provider. For example, `Microblink`.                                      |
| `documentIds`            | Array  | Array of verified Document IDs.                                                                                    |

The `documentVerificationId` is selected from the documents used for the verification using the same rules as for `DOCUMENT_VERIFICATION_FINISHED`.
The document with the worst outcome (`FAILED`, then `REJECTED`, then `ACCEPTED`) is used, the front side wins a tie, and remaining ties are resolved by the document type order (`ID_CARD`, `PASSPORT`, `DRIVING_LICENSE`, then other types).

**Reject Reason Format**

Possible values of the `rejectReason` field:

- `Some documents in the set were rejected by the provider`
- `Some documents in the set were rejected by the internal configuration`
- `Document data crosscheck failed for fields: [{field}, {field}...]`, eg. `Document data crosscheck failed for fields: [firstName, lastName, dateOfBirth]`

All `field` values are `firstName`, `lastName` and `dateOfBirth`.


### Event data for PRESENCE_CHECK_FINISHED

This contains the results of the verification provider.

```json
{
    "presenceCheck": {
        "status": "ACCEPTED",
        "rejectReason": null,
        "errorDetail": null,
        "provider": "iProov",
        "score": Number,
        "presenceCheckResult": {
            "frame": "String",
            "details" : [
                {
                    "type": "String",
                    "code": "String",
                    "message": "String"
                }
            ]
        }
    }
}
```

| Attribute                             | Type   | Description                                                                                                                                                                                         |
|:--------------------------------------|:-------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `status`                              | String | Status of the verification. Supported values are `ACCEPTED`, `REJECTED` and `FAILED`.                                                                                                               |
| `rejectReason`                        | String | Reject reason in case of `status` is `REJECTED`. Otherwise is `null`. For iProov the value is always `Rejected by provider`, the diagnostics are in `details`.                                      |
| `errorDetail`                         | String | Error detail in case of `status` is `FAILED`. Otherwise is `null`.                                                                                                                                  |
| `provider`                            | String | Name of the configured external biometry/presence-check provider. For example, `iProov`.                                                                                                            |
| `score`                               | Number | Outcome confidence of the verification check on scale 0-10.                                                                                                                                         |
| `presenceCheckResult.frame`           | String | Photo/image from the biometry session, encoded in base64.                                                                                                                                           |
| `presenceCheckResult.details`         | Array  | Diagnostics of the rejection, a list of items, see [Details](#details-of-presence-check-rejection). Present only for `REJECTED` and only for providers supporting it (iProov); otherwise is `null`. |
| `presenceCheckResult.details.type`    | String | Kind of the item: `fail_categories`, `feedback_codes` or `signals`.                                                                                                                                 |
| `presenceCheckResult.details.code`    | String | Value of the item, see below.                                                                                                                                                                       |
| `presenceCheckResult.details.message` | String | `Fail` for `signals`, otherwise the attribute is omitted.                                                                                                                                           |


#### Details of presence check rejection

The `details` attribute is intended for the integrator only. It is never exposed to the mobile application, the mobile status API returns only the generic `presenceCheckRejected` error.
It is `null` for `ACCEPTED`, `FAILED` and for providers that do not support diagnostics (for example Innovatrics).
For an iProov rejection it is always present; when iProov returns no codes and no failed signals, it is an empty array.

The structure is a flat list, analogous to `details` of the document verification.

```json
{
    "details": [
        {"type": "fail_categories", "code": "user_related_issue"},
        {"type": "feedback_codes", "code": "user_obscured_face"},
        {"type": "signals", "code": "multiple_faces-single_face", "message": "Fail"}
    ]
}
```

| `type`            | `code`                                                                                                                                                                                                       |
|:------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `fail_categories` | iProov `fail_categories`, a high-level category of the failure: `error`, `network_timeout`, `suspected_attack` or `user_related_issue`. One item per category.                                               |
| `feedback_codes`  | iProov `feedback_codes`, a specific reason of the failure, see [Feedback codes](#feedback-codes). One item per code.                                                                                         |
| `signals`         | A failed iProov signal (explicit `false`): `anti_spoofing`, `matching`, `multiple_faces-single_face` or `multiple_faces-face_consistent`. Signals that passed or were not returned by iProov are not listed. |


#### Feedback codes

Possible values of `code` for the `feedback_codes` type, taken from the iProov API definition:

| Code                              | Description                                                                |
|:----------------------------------|:---------------------------------------------------------------------------|
| `error`                           | Generic processing or system error.                                        |
| `timeout`                         | A processing step exceeded its time limit.                                 |
| `network_timeout`                 | Connectivity or latency prevented timely completion.                       |
| `frames_blurry`                   | Captured frames were too blurry to assess.                                 |
| `suspected_impersonation_attack`  | Possible impersonation (face did not match).                               |
| `suspected_injection_attack`      | Possible digital injection of imagery.                                     |
| `suspected_presentation_attack`   | Possible presentation attack (e.g. printed photo or screen).               |
| `user_information_inconclusive`   | Not enough information to reach a confident decision.                      |
| `user_blocked`                    | The user is blocked.                                                       |
| `env_too_bright`                  | The capture environment was too bright.                                    |
| `env_too_dark`                    | The capture environment was too dark.                                      |
| `user_cancelled`                  | The user cancelled the session.                                            |
| `user_eyes_closed`                | The user's eyes were closed.                                               |
| `user_glasses`                    | Glasses or eyewear affected the capture.                                   |
| `user_multiple_faces`             | More than one face was detected.                                           |
| `user_not_found`                  | The user could not be found or identified (not yet released, Verify only). |
| `user_obscured_face`              | The face was partially obscured.                                           |
| `user_sunglasses`                 | Sunglasses were detected.                                                  |

The codes are intended for the integrator only. Values such as `suspected_*` and `user_blocked` must not be shown to the end user.
A value unknown to the Onboarding Server (for example a code newly added by iProov) is skipped.


#### Details of presence check rejection

The `presenceCheckResult.details` attribute is intended for the integrator only. It is never exposed to the mobile application, the mobile status API returns only the generic `presenceCheckRejected` error.
It is `null` for `ACCEPTED`, `FAILED` and for providers that do not support diagnostics (for example Innovatrics).
For an iProov rejection it is always present; when iProov returns no codes and no failed signals, it is an empty array.

The structure is a flat list, analogous to `details` of the document verification.

```json
{
    "presenceCheckResult": {
        "details": [
            {"type": "fail_categories", "code": "user_related_issue"},
            {"type": "feedback_codes", "code": "user_obscured_face"},
            {"type": "signals", "code": "multiple_faces-single_face", "message": "Fail"}
        ]
    }
}
```

| Attribute | Type   | Description                                                         |
|:----------|:-------|:--------------------------------------------------------------------|
| `type`    | String | Kind of the item: `fail_categories`, `feedback_codes` or `signals`. |
| `code`    | String | Value of the item, see below.                                       |
| `message` | String | `Fail` for `signals`, otherwise the attribute is omitted.           |

| `type`            | `code`                                                                                                                                                                                                       |
|:------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `fail_categories` | iProov `fail_categories`, a high-level category of the failure: `error`, `network_timeout`, `suspected_attack` or `user_related_issue`. One item per category.                                               |
| `feedback_codes`  | iProov `feedback_codes`, a specific reason of the failure, see [Feedback codes](#feedback-codes). One item per code.                                                                                         |
| `signals`         | A failed iProov signal (explicit `false`): `anti_spoofing`, `matching`, `multiple_faces-single_face` or `multiple_faces-face_consistent`. Signals that passed or were not returned by iProov are not listed. |


#### Feedback codes

Possible values of `code` for the `feedback_codes` type, taken from the iProov API definition:

| Code                              | Description                                                                |
|:----------------------------------|:---------------------------------------------------------------------------|
| `error`                           | Generic processing or system error.                                        |
| `timeout`                         | A processing step exceeded its time limit.                                 |
| `network_timeout`                 | Connectivity or latency prevented timely completion.                       |
| `frames_blurry`                   | Captured frames were too blurry to assess.                                 |
| `suspected_impersonation_attack`  | Possible impersonation (face did not match).                               |
| `suspected_injection_attack`      | Possible digital injection of imagery.                                     |
| `suspected_presentation_attack`   | Possible presentation attack (e.g. printed photo or screen).               |
| `user_information_inconclusive`   | Not enough information to reach a confident decision.                      |
| `user_blocked`                    | The user is blocked.                                                       |
| `env_too_bright`                  | The capture environment was too bright.                                    |
| `env_too_dark`                    | The capture environment was too dark.                                      |
| `user_cancelled`                  | The user cancelled the session.                                            |
| `user_eyes_closed`                | The user's eyes were closed.                                               |
| `user_glasses`                    | Glasses or eyewear affected the capture.                                   |
| `user_multiple_faces`             | More than one face was detected.                                           |
| `user_not_found`                  | The user could not be found or identified (not yet released, Verify only). |
| `user_obscured_face`              | The face was partially obscured.                                           |
| `user_sunglasses`                 | Sunglasses were detected.                                                  |

The codes are intended for the integrator only. Values such as `suspected_*` and `user_blocked` must not be shown to the end user.
A value unknown to the Onboarding Server (for example a code newly added by iProov) is skipped.


### Event data for PROCESS_FINISHED

This contains final process data.

```json
{
    "process": {
        "status": "FINISHED",
        "errorDetail": null,
        "deviceData": {
            "locale": "EN",
            "ipAddress": null,
            "httpUserAgent": null,
            "fdsData": Object
        }
    }
}
```

| Attribute                  | Type   | Description                                                                                                          |
|:---------------------------|:-------|:---------------------------------------------------------------------------------------------------------------------|
| `status`                   | String | Status of the process. Supported values are `FINISHED` and `FAILED`.                                                 |
| `errorDetail`              | String | Error detail in case of `status` is `FAILED`. Otherwise is `null`.                                                   |
| `deviceData.locale`        | String | Client locale recorded during process initialization.                                                                |
| `deviceData.ipAddress`     | String | Client IP address. Keep in mind that IP Address can change during Onboarding process.                                |
| `deviceData.httpUserAgent` | String | Client User-Agent recorded during process initialization.                                                            |
| `deviceData.fdsData`       | Object | Optional FDS data sent from the mobile device during Onboarding initialization using `/api/onboarding/start` method. |
