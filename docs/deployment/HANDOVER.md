# Handover & production deployment

Everything an operator needs to run WheelShift Pro backend in production. For the architecture see
[CONTRIBUTING.md](../../CONTRIBUTING.md); for Kafka details see [KAFKA.md](KAFKA.md); to onboard a developer see
[ONBOARDING.md](../ONBOARDING.md).

## 1. What runs in production

| Component | Required | Notes |
|---|---|---|
| **Backend** (this repo) | yes | Spring Boot 4.0.3, Java 17, one container from the `production` stage of the [Dockerfile](../../Dockerfile). Port 8080. Stateless: scale horizontally (scheduled jobs are protected by ShedLock in Redis). |
| **MySQL 8.0** | yes | Schema is created and migrated by Flyway at startup (49 migrations, `V1`–`V49`). |
| **Redis 7** | yes | Cache, scheduler locks (ShedLock), login rate limits, SSE fan-out. The `prod` profile connects with **TLS on** (`spring.data.redis.ssl.enabled=true`). |
| **Kafka** (3+ brokers, TLS + SASL) | yes | Notification delivery only. A managed service is recommended. See [KAFKA.md](KAFKA.md). |
| **Object storage** (S3 or S3-compatible) | recommended | `FILE_STORAGE_TYPE=s3` is the prod default. `local` needs a persistent volume at `/app/uploads`. |
| **Firebase project** | for the mobile app | Without `FCM_CREDENTIALS_FILE` push notifications are only logged. |
| **SMTP server** | recommended | Without `SPRING_MAIL_HOST` emails are only logged, so password reset and invitations will not reach anybody. |
| **AI service** (separate repo/service) | optional | Similar-vehicle recommendations and lead scoring. If it is down or `AI_SERVICE_ENABLED=false` those endpoints degrade, nothing else is affected. |
| **Reverse proxy / load balancer with TLS** | yes | Terminates HTTPS and forwards `X-Forwarded-For` / `X-Forwarded-Proto` (login rate limits are per client IP). |
| Frontend | separate repo | Its public origin goes into `CORS_ALLOWED_ORIGINS` and `APP_FRONTEND_URL`. |

## 2. Environment variables

Set these on the container (secret store / orchestrator, never in git). `application-prod.properties` has **no
defaults** for the ones marked *required*; the app fails to start without them.

### Required

| Variable | Example / how to generate | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` | Selects `application-prod.properties`. |
| `DB_URL` | `jdbc:mysql://db-host:3306/wheelshift_db?useSSL=true&serverTimezone=UTC` | JDBC URL. |
| `DB_USERNAME`, `DB_PASSWORD` | | Needs DDL rights (Flyway) on the schema, including `TRIGGER` (see §4). |
| `REDIS_HOST` | | `REDIS_PORT` defaults to 6379. |
| `REDIS_PASSWORD` | | Set it, even to an empty string if the instance has no password. |
| `JWT_SECRET` | `openssl rand -hex 32` | Min. 32 bytes. The app refuses to start with the shipped default (`JwtSecretGuard`). Changing it logs everybody out. |
| `CORS_ALLOWED_ORIGINS` | `https://app.example.com` | Comma-separated, patterns allowed, never `*`. |
| `KAFKA_BOOTSTRAP_SERVERS` | `broker1:9094,broker2:9094` | The default (`localhost:9092`) is a dev value. |
| `KAFKA_SASL_JAAS_CONFIG` | `org.apache.kafka.common.security.scram.ScramLoginModule required username="..." password="...";` | With the defaults `KAFKA_SECURITY_PROTOCOL=SASL_SSL`, `KAFKA_SASL_MECHANISM=SCRAM-SHA-512`. |

### First start only: the first administrator

The demo accounts (`admin123`) are always disabled in prod, so a new database has nobody who can log in. Set these
for the **first start**, log in, then **remove them**. They are used only while no active SUPER_ADMIN exists.

| Variable | Notes |
|---|---|
| `BOOTSTRAP_ADMIN_EMAIL` | |
| `BOOTSTRAP_ADMIN_PASSWORD` | 12+ characters. |
| `BOOTSTRAP_ADMIN_NAME` | Default `Administrator`. |

### Strongly recommended

| Variable | Default | Purpose |
|---|---|---|
| `FILE_STORAGE_TYPE` | `s3` | `s3` or `local`. |
| `S3_BUCKET_NAME`, `AWS_REGION` (default `ap-south-1`) | | Bucket must exist; the app checks it at startup (`file.storage.s3.verify-on-startup`). |
| `AWS_ACCESS_KEY`, `AWS_SECRET_KEY` | empty | Leave **both** empty to use the instance/task IAM role; set **both** otherwise. |
| `S3_ENDPOINT`, `S3_PATH_STYLE_ACCESS` | empty / false | Only for MinIO or other S3-compatible stores. |
| `FILE_STORAGE_BASE_PATH` | `/app/uploads` | Only with `FILE_STORAGE_TYPE=local`. Mount a persistent volume. |
| `FILE_URL_SIGNING_SECRET` | `JWT_SECRET` | Signs file download URLs. Set separately to rotate independently. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` (587), `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | empty | SMTP. `SPRING_MAIL_SMTP_AUTH` / `SPRING_MAIL_STARTTLS` default `true`. |
| `NOTIFICATION_EMAIL_FROM` | `no-reply@wheelshift.local` | Set to a real, SPF/DKIM-aligned address. |
| `FCM_CREDENTIALS_FILE` | empty | Path of the Firebase service-account JSON file, for push notifications to the mobile app. Empty: pushes are only logged. Mount it as a secret; startup fails if it cannot be read. |
| `REFRESH_TOKEN_TTL_DAYS` | `30` | Days a phone can go unused before its user must log in again. |
| `APP_FRONTEND_URL` | `http://localhost:3000` | Base of the links in reset-password and invitation emails. |
| `FORWARD_HEADERS_STRATEGY` | `native` | Use `none` if the app is exposed without a proxy. |
| `AI_SERVICE_BASE_URL`, `AI_SERVICE_API_KEY`, `AI_SERVICE_ENABLED` | localhost:8000 / **see §6** / true | The key must match the AI service's `API_KEY`. |
| `KAFKA_TOPIC_REPLICAS` (3), `KAFKA_MIN_INSYNC_REPLICAS` (2), `KAFKA_SECURITY_PROTOCOL`, `KAFKA_SASL_MECHANISM` | | Enforced at startup by `KafkaProductionGuard`. |
| `NOTIFICATION_DEFAULT_TIME_ZONE` | `UTC` | Quiet-hours time zone for employees who have none. |
| `JWT_EXPIRATION_MS` | `86400000` | Token lifetime (24 h). |
| `SSL_ENABLED` | `false` | Leave `false` when TLS is terminated by the proxy. |

A template is in [.env.example](../../.env.example).

## 3. Build and run

```bash
# Build the production image (skips tests; run them in CI)
docker build --target production -t wheelshift-backend:<version> .

# Run (example)
docker run -d --name wheelshift-backend -p 8080:8080 \
  --env-file prod.env \
  -v wheelshift_uploads:/app/uploads \        # only needed for FILE_STORAGE_TYPE=local
  wheelshift-backend:<version>
```

* Without Docker: `mvn clean package -DskipTests`, then `java -jar target/WheelShiftPro-*.jar` with the same variables.
* The image runs as a non-root user, has a `HEALTHCHECK` on `/actuator/health`, and shuts down gracefully (30 s).
* Give the JVM memory limits through the orchestrator (for example `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75`).
* Start order is not critical, but MySQL, Redis and Kafka must be reachable at startup. Kafka and S3 problems fail
  the start on purpose (topics and bucket are verified) rather than failing later at runtime.

### First deploy checklist

1. Provision MySQL, Redis, Kafka (topics may be pre-created, see KAFKA.md), the S3 bucket and the SMTP account.
2. Grant the DB user rights (§4).
3. Set the environment variables (§2), including the `BOOTSTRAP_ADMIN_*` pair.
4. Start one instance and watch the log for `Started WheelShiftProApplication`; Flyway applies all migrations.
5. `GET /actuator/health` returns `UP`. Log in with the bootstrap admin through `POST /api/v1/auth/login`.
6. **Remove `BOOTSTRAP_ADMIN_*`** and redeploy. Create the other employees through the API (they receive an
   invitation email).
7. Point the frontend at the API, then scale out if required.

## 4. Database

* Create an empty schema (`utf8mb4`). The user needs `SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX,
  REFERENCES, TRIGGER` on it. Flyway tracks versions in `flyway_schema_history`.
* **Triggers:** migration `V19` creates triggers. On a server with binary logging (RDS, Aurora, most managed MySQL)
  set `log_bin_trust_function_creators = 1` in the parameter group, otherwise the migration fails with error 1419.
* `spring.flyway.clean-disabled=true`, so nothing can wipe the schema. Never edit an applied migration; add a new
  `V<n+1>__...sql` (see CONTRIBUTING §6).
* Flyway runs **at app startup**. With several instances starting at once Flyway takes a lock; this is safe.
* Back up the database daily (managed snapshots) and test a restore. File bytes live in S3 (enable bucket
  versioning) or the uploads volume (back it up too).
* Timestamps are stored and served in UTC.

## 5. Operating it

| Topic | Details |
|---|---|
| Health | `GET /actuator/health` is public. Details are shown only to SUPER_ADMIN. |
| Metrics | `GET /actuator/prometheus` needs an `Authorization: Bearer <JWT>` of an authorised employee. Use a dedicated low-privilege service account for the scraper, or expose it only on an internal network. |
| Logs | Plain text on stdout and `logs/` (rolling, `wheelshiftpro.log` and `error.log`). In prod the root level is `WARN` and `com.wheelshiftpro` is `INFO`. Every request carries a correlation id. |
| Scheduled jobs | Event reminders (hourly), overdue tasks (08:00), reservation expiry (5 min), storage capacity (hourly), notification digest (hourly) and the notification republish job (1 min). Locked in Redis so only one instance runs each. Disable all with `wheelshift.scheduling.enabled=false`. |
| Notifications | Kafka topics `notification.jobs.inapp` / `.email` / `.push` (+ `.DLT`). Messages that keep failing land in the `.DLT` topics and must be inspected and replayed by hand. Jobs in `FAILED` state are visible through the notification API. |
| API docs | Swagger UI at `/swagger-ui.html`, OpenAPI at `/api-docs`. Consider blocking them at the proxy in production. |
| Switching storage to S3 later | Run `scripts/migrate-uploads-to-s3.sh <uploads-dir> <bucket>`, then set `FILE_STORAGE_TYPE=s3` (see [S3 guide](../file-handling/S3_MIGRATION_GUIDE.md)). |
| Rotating secrets | `JWT_SECRET`: all sessions end. `FILE_URL_SIGNING_SECRET`: issued file URLs stop working. DB / Redis / Kafka credentials: update the variables and restart. |
| Upgrading | Build the new image, deploy (rolling restart is fine, migrations are forward-only). To roll back the code after a migration ran, restore the database or write a compensating migration; there are no automatic down-migrations. |

### Troubleshooting

| Symptom | Likely cause |
|---|---|
| Fails with `Could not resolve placeholder 'DB_URL'` (or `REDIS_HOST`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`...) | A required variable is missing. |
| `jwt.secret ... must be at least 32 bytes` / `public default` | Set `JWT_SECRET` (`openssl rand -hex 32`). |
| `KafkaProductionGuard` refuses to start | Replicas < 3, min-insync < 2, or a plaintext protocol. See KAFKA.md. |
| Start fails creating topics | The Kafka principal lacks `Create` on `notification.*`: grant it, or pre-create the six topics. |
| Endless `UNKNOWN_TOPIC_OR_PARTITION` warnings | The topics do not exist and the broker has auto-create off. The `KafkaAdmin` bean in `KafkaConfig` creates them at startup; check the app can reach the broker and has `Create`. |
| Flyway error 1419 on V19 | `log_bin_trust_function_creators` (see §4). |
| Redis `SSL`/connection errors | The prod profile expects TLS. For a plain Redis set `SPRING_DATA_REDIS_SSL_ENABLED=false`. |
| `file.storage.s3.access-key and secret-key must both be set` | Set both or neither (IAM role). |
| Upload returns 400 `MISSING_PART` | The multipart field must be named `file` (`files` for batch). |
| Nobody can log in on a new install | Set `BOOTSTRAP_ADMIN_EMAIL` / `PASSWORD` and restart. |
| Emails do not arrive | `SPRING_MAIL_HOST` is not set (emails are logged only), or the SMTP credentials are wrong. |

## 6. Security items to action before go-live

These are findings from the handover review, not yet fixed in the code:

1. **A default AI-service API key is committed** in `application.properties` (`ai.service.api-key`). Rotate the key
   on the AI service, set `AI_SERVICE_API_KEY`, and remove the default from the file.
2. **`docker-compose.yml` and `docker-compose-dev.yml` contain database passwords** (`wheelshift_root_2025`, ...).
   They are for local use only; never reuse them, and move them to a `.env` file if the compose files are used
   anywhere shared.
3. The `origin` Git remote of some clones embeds a personal access token in its URL. Revoke it, create a new
   token and let a credential helper store it.
4. `/swagger-ui.html` and `/api-docs` are public. Restrict them at the proxy if the API is internet-facing.
5. `docker-compose.yml` (non-dev) creates the database `wheelshift`, while the application defaults to
   `wheelshift_db`; always pass `DB_URL` explicitly.
6. No CI workflow file is currently committed (`.github/` is untracked). Add one that runs the unit and Testcontainers
   integration tests before deploying (see CONTRIBUTING §9; the integration tests need Docker).

## 7. Handover checklist (owner to owner)

- [ ] Repository access and branch protection for `master` (PR + passing checks).
- [ ] Access to: cloud account, MySQL, Redis, Kafka service, S3 bucket, SMTP, DNS/proxy, the AI service, monitoring.
- [ ] Where the production secrets live and who can read them.
- [ ] A SUPER_ADMIN account for the new owner; bootstrap variables removed.
- [ ] Backups verified by an actual restore.
- [ ] Rotation of: the committed AI key, any token that ever appeared in a Git remote URL, and all dev passwords.
- [ ] Alerting on: health check, 5xx rate, DB / Redis / Kafka connectivity, `.DLT` topic message count, `FAILED`
      notification jobs, disk (if local storage).
- [ ] Walk-through of [ONBOARDING.md](../ONBOARDING.md) with the new maintainer.
