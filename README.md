# CloudLedger Cost Detective — Java backend

Spring Boot 3.5 / Java 21 implementation of the read-only AWS cost scanner. It is
feature-equivalent to the Python backend in the repository root: Google OAuth +
JWT, AWS role linking, eight deterministic rules, portfolio/action board, scan
history/CSV/comparison, Gemini explanations, Cost Explorer caching, customer
automation, and operator weekly email/Slack delivery.

## Requirements

- Java 21+ (the build targets 21)
- Maven 3.9+
- PostgreSQL 14+ for a real deployment
- Optional: Google OAuth credentials, Gemini API key, SMTP or Slack webhook

Tests use H2 and mocked AWS SDK clients; they do not call AWS, Google, Gemini,
SMTP or Slack.

## Configuration

All settings are environment variables bound in `AppProperties`:

| Variable | Purpose |
|---|---|
| `JWT_SECRET` | Required HMAC key, at least 32 characters |
| `DATABASE_URL` | `postgres://user:pass@host:port/db`; converted to JDBC settings at startup |
| `JDBC_DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | PostgreSQL connection |
| `APP_BASE_URL`, `FRONTEND_ORIGIN` | Public API URL and allowed browser origin |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google OAuth (optional; API still starts) |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | Optional AI explanations |
| `AWS_REGION` | Region for the app's own AWS identity |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | Credentials for the IAM user that assumes the customer role (`AWS_ROLE_ARN`/`AWS_SESSION_TOKEN`/`AWS_PROFILE` must **not** be set) |
| `PRICE_TABLE` | `classpath:prices.json` or a file URL with the same schema |
| `COST_CACHE_TTL_SECONDS` | Cost Explorer cache TTL (default 86400) |
| `DELIVERY_CHANNEL` | `none`, `email` or `slack` (legacy weekly delivery) |
| `DELIVERY_USER_IDS` | Comma-separated local user IDs opted into weekly delivery |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_STARTTLS` | Email transport |
| `SLACK_WEBHOOK_URL` | HTTPS Slack incoming webhook (`hooks.slack.com` / `hooks.slack-gov.com`) |
| `WEEKLY_REPORT_DAY`, `WEEKLY_REPORT_HOUR`, `WEEKLY_REPORT_MINUTE` | Legacy weekly dispatch, Monday=0, UTC |
| `DEV_AUTH_ENABLED` | Password-less `/auth/dev/login` (see the security note below) |
| `PILOT_ALLOWED_EMAILS` | Optional comma-separated pilot allowlist |
| `WORKERS_ENABLED` | Run in-process scan scheduler, automation and maintenance jobs |

The API applies Flyway migration `V1__baseline.sql` on startup. It consolidates
the Python Alembic migrations through `0006`, so point it at a fresh database or
a database already at that schema; do not run both migration tools against the
same schema history table.

### AWS principal (app side, not per customer)

To verify a customer's role the app calls STS `AssumeRole` with its **own**
credentials — it never uses the customer's key. Set these on the Render service:

| Key | Value |
|---|---|
| `AWS_ACCESS_KEY_ID` | Key of IAM user `CloudLedgerRenderOperator` (in your AWS account `873851888267`) |
| `AWS_SECRET_ACCESS_KEY` | Its secret, shown once when the key is created |
| `AWS_REGION` / `AWS_DEFAULT_REGION` | `us-east-1` |

`AWS_REGION` is already pinned in `render.yaml`. The two credential keys are
declared there as `sync: false`, so the blueprint never overwrites values you
enter by hand — but they still have to exist on the service, otherwise Verify
fails with *"AWS is unavailable or the app's AWS credentials are missing"*.

Add them in the Render dashboard (**Environment → Add Environment Variable**).
They live on the service, not in the repo: `.gitignore` excludes `.env`, and
`render.yaml` declares them as `sync: false` so a blueprint sync leaves
the values alone. Do **not** set
`AWS_SESSION_TOKEN` (invalid with a long-lived key), `AWS_PROFILE` (not used in
containers), or `AWS_ROLE_ARN` (that is the *customer* role we assume, not an
identity for us). Committing real keys is blocked by `.gitignore` (`.env`).

Register `APP_BASE_URL + /auth/google/callback` as the Google OAuth redirect URI.
The frontend opens `/auth/google/login?popup=1`; the success handler posts the
token only to `FRONTEND_ORIGIN`.

## Deploy

The dashboard ships inside the jar, so the whole app is one folder, one image and
one URL — no separate frontend host, build step or API URL to configure:

```bash
docker build -t cloudledger-cost-detective .
docker run -p 8080:8080 -e JWT_SECRET=... -e DATABASE_URL=postgres://... \
  -e DEV_AUTH_ENABLED=true cloudledger-cost-detective
```

Open `http://localhost:8080/` for the dashboard; the API lives on the same
origin. On Render, commit the included `render.yaml` and let the blueprint create
the web service and database together (one deploy).

> `DEV_AUTH_ENABLED=true` issues a JWT to anyone who calls `/auth/dev/login`.
> Enable it only for demos, and disable it once Google OAuth is configured.

## Run

```bash
export JWT_SECRET="$(python3 -c 'import secrets; print(secrets.token_urlsafe(48))')"
export JDBC_DATABASE_URL="jdbc:postgresql://localhost:5432/cost_detective"
mvn spring-boot:run
```

API docs: `http://localhost:8080/docs`. Liveness: `/health`. Readiness: `/ready`
(checks PostgreSQL and the scan-worker heartbeat).

```bash
mvn -o test          # unit, rule, API and delivery tests
mvn -DskipTests package
docker build -t cloudledger-cost-detective .
```

## Delivery behaviour

- **Customer automation** (`/accounts/{id}/automation`) runs daily/weekly scans
  and sends owner-only email reports. Schedules are off by default.
- **Operator weekly delivery** creates one deduplicated scan/delivery per
  account/week for `DELIVERY_USER_IDS`, then sends after the scan finishes over
  `DELIVERY_CHANNEL`. It is disabled unless both the channel and allowlist are
  configured.
- Each report gets one send attempt. Transport failures are recorded and never
  retried automatically, because retrying an ambiguous acknowledgement could
  duplicate the message.
- Slack payloads disable mentions, markup, link previews and redirects, and
  escape report text. Webhook URLs are never logged.
- Maintenance marks stale scans and unconfirmed deliveries failed after worker
  interruption. Start a new scan after recovery.

## Deliberate differences from the Python backend

- No Redis/ARQ. Scans are claimed directly from PostgreSQL with
  `FOR UPDATE SKIP LOCKED`, and schedulers run in-process. Multiple replicas are
  safe for scans and weekly dispatch; readiness checks the worker heartbeat
  instead of Redis.
- The legacy weekly and customer automation paths are both implemented, but
  customer automation remains email-only, matching the Python product.
- Flyway replaces Alembic and the baseline is a single consolidated migration.

## Scope and safety

Scans are read-only. Savings use the illustrative `prices.json` table, are
estimates rather than billing quotes, and unknown prices claim zero savings.
The app never stores customer AWS keys, does not modify AWS resources, and
requires human review before any remediation.
