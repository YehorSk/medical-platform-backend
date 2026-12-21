# Notification history: client integration guide

Instructions for implementing the notification list in the client apps (Android and Compose Multiplatform desktop) against the `medical-platform-backend` API.

## What it is for

The backend already sends every notification live: FCM on Android, and a WebSocket `NOTIFICATION` message on desktop. It now also **stores** every notification. When a user was offline, the app fetches what it missed from the endpoints below.

The server sends **no display text** in the history, only a `type` and an id. **The client builds the title and body from `type`**, in the user's language, and uses `referenceId` to open the right screen.

## Authentication

All endpoints need the normal access token:

```
Authorization: Bearer <accessToken>
```

Every endpoint works only on the **current user's own** notifications. There is no user id parameter.

## Common response wrappers

Success, with data:

```json
{ "data": <T>, "message": "" }
```

Success, without data:

```json
{ "message": "" }
```

Error (any 4xx from the app):

```json
{
  "status": 404,
  "errorCode": "NOTIFICATION_NOT_FOUND",
  "message": "Notification not found",
  "timestamp": "2026-11-29T18:20:00.123Z",
  "path": "/api/notifications/3f2b.../read",
  "errors": null
}
```

All ids are UUID strings, and all timestamps are ISO-8601 UTC strings (an `Instant`).

## Endpoints

### 1. List notifications

`GET /api/notifications?unreadOnly=false&page=0&size=20`

| Query param | Type | Default | Notes |
|---|---|---|---|
| `unreadOnly` | boolean | `false` | `true` returns only unread notifications |
| `page` | int | `0` | Starts at 0; negative values are treated as 0 |
| `size` | int | `20` | Clamped to the range 1–50 |

Results are sorted newest first, by `createdAt`.

Response `200`:

```json
{
  "data": {
    "content": [
      {
        "id": "8c1e0d3a-2f4b-4c1e-9a55-0b6f2d7e9a10",
        "type": "NEW_MESSAGE",
        "referenceId": "b7d4c2e1-5a3f-4e8b-9c6d-1f2a3b4c5d6e",
        "createdAt": "2026-11-29T17:45:12.345Z",
        "read": false
      }
    ],
    "page": 0,
    "size": 20,
    "hasNext": false,
    "totalElements": 1,
    "totalPages": 1
  },
  "message": ""
}
```

For paging, keep loading `page + 1` while `hasNext` is `true`.

### Unread badge

There is no unread-count endpoint. **Count unread items in the client's local DB** (`read == false`).

The local count is only correct after a sync, so on app start, return to foreground and network reconnect, page through `GET /api/notifications?unreadOnly=true` and save the results locally. A notification read on another device stays unread here until the next sync.

If you need the server's number without syncing everything, call `GET /api/notifications?unreadOnly=true&size=1` and read `data.totalElements`.

### 2. Mark one as read

`POST /api/notifications/{id}/read` (no request body)

- `200` `{ "message": "" }` on success. Calling it again for a notification that's already read also returns `200`, so it's safe to retry.
- `404` `NOTIFICATION_NOT_FOUND` if the id doesn't exist **or** belongs to another user. Both cases give the same response on purpose. Treat it as "remove from the local list".
- `400` if `{id}` isn't a valid UUID.

### 3. Mark all as read

`POST /api/notifications/read-all` (no request body)

Response `200` `{ "message": "" }`.

### Errors for every endpoint

- `401` or `403`: the token is missing or expired. Refresh it the same way as for every other API call.
- `429` `RATE_LIMIT_EXCEEDED`: if rate limiting applies.

## Notification types

`type` is one of these strings. Map each one to a localized title and body, and to the screen that `referenceId` opens:

| `type` | `referenceId` is | Suggested text | Opens |
|---|---|---|---|
| `NEW_MESSAGE` | conversation id | "New messages in chat" | Chat conversation |
| `APPOINTMENT_REQUESTED` | appointment id | "New appointment request" | Appointment detail |
| `APPOINTMENT_RESCHEDULED` | appointment id | "An appointment was rescheduled" | Appointment detail |
| `APPOINTMENT_CONFIRMED` | appointment id | "Your appointment was confirmed" | Appointment detail |
| `APPOINTMENT_REJECTED` | appointment id | "Your appointment request was declined" | Appointment detail |
| `APPOINTMENT_CANCELLED` | appointment id | "An appointment was cancelled" | Appointment detail |
| `APPOINTMENT_REMINDER` | appointment id | "You have an upcoming appointment" | Appointment detail |
| `ATTACHMENT_SCAN_FAILED` | medical record id | "A file upload could not be verified, please upload it again" | Medical record detail |
| `MEDICAL_EXPORT_READY` | export id | "Your PDF is ready to download" | Exports list / `GET /api/exports/{id}/file` |
| `MEDICAL_EXPORT_FAILED` | export id | "Your PDF could not be created, please try again" | Exports list |

**The backend can add new types later.** The client must not crash on an unknown `type`. Parse it into an `UNKNOWN` fallback (for example with a generic "You have a new update" text that opens nothing), and don't use a strict enum deserializer that throws.

Tapping a notification loads the target through its normal endpoint, such as the conversation or the appointment. That endpoint does its own access check. If it returns 403 or 404, for example because access was revoked, show the usual "not available" state.

## Collapsing

The server keeps **one unread notification per (type, referenceId)**. Ten new chat messages in the same conversation produce a single `NEW_MESSAGE` item, and its `createdAt` moves to the latest message. After the user reads it, the next message creates a new item. So the client doesn't need to group notifications itself.

## Retention

Read notifications are deleted after about 30 days, and every notification after about 90 days. Don't rely on old history being there.

## Link with live pushes

Live pushes now include the history id in their data map:

- **FCM (Android):** `message.data["notificationId"]`
- **WebSocket (desktop):** the message has `type = "NOTIFICATION"`, and its `payload` is a JSON **string** containing `{ "title", "body", "data" }`, where `data["notificationId"]` holds the id.

`data["type"]` is the same value as `type` in the history API (`NEW_MESSAGE`, `APPOINTMENT_CONFIRMED`, `ATTACHMENT_SCAN_FAILED`, ...), so parse it with the same `NotificationType.from(...)` for both pushes and history (e.g. to pick the icon). The old lowercase values (`new_message`, `appointment_confirmed`, ...) are no longer sent.

The other `data` keys: `conversationId`, `appointmentId`, `dateTime`, `medicalRecordId`, `attachmentId`, `status`, depending on the type.

`notificationId` is missing if the server failed to store the notification, which is rare. Handle a null value.

When the user opens a push, call `POST /api/notifications/{notificationId}/read`, so the history and the badge stay in sync.

## Recommended client flow

1. **App start, return to foreground, or network reconnect:** page through `GET /api/notifications?unreadOnly=true` and save the results in the local DB. Compute the badge from the local DB.
2. **Notification screen:** page through `GET /api/notifications`, render each row from the type mapping, and style unread rows (`read: false`) differently.
3. **Tap a row:** call `POST /{id}/read` without waiting for it (fire-and-forget, retry later if it fails), update the row locally, and go to the target screen.
4. **"Mark all as read" button:** call `POST /read-all`, then mark all local rows as read, which sets the badge to 0.
5. **A live push arrives while the app is open:** save it locally as unread, using `notificationId` as the id. If a row with that id already exists, update it, because the server collapses repeated events into one row.

## Suggested client models (Kotlin)

```kotlin
@Serializable
data class ApiResponseWithData<T>(val data: T, val message: String = "")

@Serializable
data class ApiResponse(val message: String = "")

@Serializable
data class PagedResponse<T>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val hasNext: Boolean,
    val totalElements: Long? = null,
    val totalPages: Int? = null
)

@Serializable
data class NotificationDto(
    val id: String,          // UUID
    val type: String,        // map to NotificationType with an UNKNOWN fallback
    val referenceId: String, // UUID
    val createdAt: String,   // ISO-8601 instant, e.g. parse with kotlinx.datetime.Instant
    val read: Boolean
)

enum class NotificationType {
    NEW_MESSAGE,
    APPOINTMENT_REQUESTED, APPOINTMENT_RESCHEDULED, APPOINTMENT_CONFIRMED,
    APPOINTMENT_REJECTED, APPOINTMENT_CANCELLED, APPOINTMENT_REMINDER,
    ATTACHMENT_SCAN_FAILED,
    MEDICAL_EXPORT_READY, MEDICAL_EXPORT_FAILED,
    UNKNOWN;

    companion object {
        fun from(value: String) = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}
```

## Security notes for the client

- Don't cache notification lists unencrypted on disk. The rows contain no medical text, but the ids still show activity on appointments and records.
- Don't log full responses. Logging ids is fine.
