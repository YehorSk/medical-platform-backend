# Medical Platform Backend

Spring Boot (Kotlin) backend. Java 21, PostgreSQL, Redis, RabbitMQ, S3 storage (RustFS), ClamAV, Mailpit.

## Prerequisites

- JDK 21
- Docker + Docker Compose
- Firebase service-account JSON in `src/main/resources/` (name must match `firebase.credentials-path` in `application.properties`)
- `JWT_SECRET_BASE64` environment variable (a base64-encoded secret, at least 256 bits)

Generate a JWT secret (PowerShell):

```powershell
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
```

## Start

1. Start the infrastructure:

   ```powershell
   docker compose up -d
   ```

   `s3-init` creates the `quarantine` and `medical-files` buckets and exits. ClamAV needs a few minutes on first start to download virus definitions.

2. Run the app:

   ```powershell
   $env:JWT_SECRET_BASE64 = "<your secret>"; ./gradlew bootRun
   ```

   Flyway runs the database migrations on startup.

Stop everything with `docker compose down` (add `-v` to wipe all data).

## Services & GUIs

| Service | Address | GUI | Credentials |
|---|---|---|---|
| PostgreSQL | `localhost:5432`, db `medical_platform` | any DB client (IntelliJ, DBeaver) | `root` / `password` |
| S3 API (RustFS) | http://localhost:9100 | — | `minioadmin` / `minioadmin` |
| S3 web console | — | http://localhost:9101 | `minioadmin` / `minioadmin` |
| Redis | `localhost:6379` | RedisInsight: http://localhost:5540 | none |
| RabbitMQ | `localhost:5672` | http://localhost:15672 | `admin` / `password` |
| Mailpit (SMTP) | `localhost:1025` | http://localhost:8025 | none |
| ClamAV | `localhost:3310` | — | — |

### S3 from the command line

The storage is S3-compatible, so the AWS CLI works with a custom endpoint (region `us-east-1`, keys above):

```powershell
aws --endpoint-url http://localhost:9100 s3 ls s3://medical-files
```

### RedisInsight

Open http://localhost:5540 and add a database. Because RedisInsight runs inside Docker, use host `redis` (the container name on the compose network) and port `6379`, not `localhost`.

## Configuration

All settings are in `src/main/resources/application.properties`. Credentials there are for local development only.

## Access to patient data

A doctor sees nothing of a patient's data without an **`APPROVED`** entry in `patient_doctor_access`. `PENDING`, `REJECTED`, `REVOKED` and no entry at all mean no access. Having written a medical record gives no rights of its own: when the patient revokes access, the doctor also loses their own records and files for that patient. The patient always sees all of their own data.

| Data | Patient | Doctor with `APPROVED` | Doctor without `APPROVED` |
|---|---|---|---|
| Medical card | own | read | 404 |
| Medical records: list, read | own | all records of the card | 404 |
| Medical records: create | — | for their own appointment | 404 |
| Attachments: list, download | own | all files of the card | 404 |
| Attachments: add | — | to records they wrote | 404 |
| Chat: send | if the doctor is `APPROVED` | yes | rejected |
| Chat: history, open conversation | always | yes | 404 |
| Chat: conversation list | all, with `active` flag | all, with last message | listed with `active: false`, no last message |
| Appointments | own | own | own (time, patient name, status), without the medical card |

Appointments stay visible so the doctor can confirm or decline a booking request; the medical card inside an appointment is returned only with `APPROVED` access.

Rules for every access path:

- **Denied looks like missing.** A denied request gets the same 404 as a resource that doesn't exist, so the response never reveals whether a patient, record or file exists.
- **Every attempt is audited.** Reads, writes and denied attempts on medical cards, records and attachments are written to `audit_logs` (`SUCCESS`, `DENIED`, `FAILED`). Audit details hold IDs only, never medical content, filenames or search text; patients see these entries in their access history.
- **The server decides the scope.** List and search endpoints always restrict to the card the caller may see; request filters can only narrow the result.
- The single check for doctors is `MedicalCardEntity.isApprovedFor(doctorId)` (`medical_records/service/MedicalRecordAccess.kt`); chat uses `PatientHasDoctorEntity.isApproved()`.
