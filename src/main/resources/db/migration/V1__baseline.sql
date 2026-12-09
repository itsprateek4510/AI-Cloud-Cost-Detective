-- Baseline schema for CloudLedger Cost Detective.
-- The legacy Python/Alembic schema is preserved so an existing deployment can
-- adopt this application without a data migration. Flyway baselines an existing
-- database at version 0, so this file only runs for new databases.
--
-- All tables are created idempotently to keep that adoption path safe.

CREATE TABLE IF NOT EXISTS users (
    id          BIGSERIAL PRIMARY KEY,
    google_sub  VARCHAR(255) NOT NULL UNIQUE,
    email       VARCHAR(320) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aws_accounts (
    id                    BIGSERIAL PRIMARY KEY,
    user_id               BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_arn              VARCHAR(2048),
    external_id           VARCHAR(128) NOT NULL UNIQUE,
    verified_at           TIMESTAMPTZ,
    verification_metadata JSONB,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_aws_accounts_user_id ON aws_accounts (user_id);

CREATE TABLE IF NOT EXISTS scans (
    id              BIGSERIAL PRIMARY KEY,
    account_id      BIGINT        NOT NULL REFERENCES aws_accounts (id) ON DELETE CASCADE,
    status          VARCHAR(16)   NOT NULL DEFAULT 'pending'
                    CHECK (status IN ('pending', 'running', 'completed', 'failed')),
    progress        INTEGER       NOT NULL DEFAULT 0 CHECK (progress BETWEEN 0 AND 100),
    savings_monthly NUMERIC(14, 2) NOT NULL DEFAULT 0,
    skipped_checks  JSONB         NOT NULL DEFAULT '[]'::jsonb,
    started_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at    TIMESTAMPTZ,
    error_message   TEXT
);
CREATE INDEX IF NOT EXISTS ix_scans_account_id ON scans (account_id);

CREATE TABLE IF NOT EXISTS findings (
    id              BIGSERIAL PRIMARY KEY,
    scan_id         BIGINT         NOT NULL REFERENCES scans (id) ON DELETE CASCADE,
    rule_id         VARCHAR(100)   NOT NULL,
    resource_id     VARCHAR(2048)  NOT NULL,
    resource_type   VARCHAR(100)   NOT NULL,
    region          VARCHAR(64)    NOT NULL,
    severity        VARCHAR(16)    NOT NULL CHECK (severity IN ('high', 'medium', 'low')),
    title           VARCHAR(255)   NOT NULL,
    description     TEXT           NOT NULL,
    savings_monthly NUMERIC(14, 2) NOT NULL DEFAULT 0 CHECK (savings_monthly >= 0),
    details         JSONB          NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_findings_scan_id ON findings (scan_id);

CREATE TABLE IF NOT EXISTS reports (
    id         BIGSERIAL PRIMARY KEY,
    scan_id    BIGINT      NOT NULL UNIQUE REFERENCES scans (id) ON DELETE CASCADE,
    content    JSONB       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS resource_reviews (
    account_id   BIGINT       NOT NULL REFERENCES aws_accounts (id) ON DELETE CASCADE,
    resource_key VARCHAR(64)  NOT NULL,
    status       VARCHAR(16)  NOT NULL DEFAULT 'open'
                 CHECK (status IN ('open', 'in_progress', 'resolved', 'dismissed')),
    owner        VARCHAR(120) NOT NULL DEFAULT '',
    note         TEXT         NOT NULL DEFAULT '',
    revision     INTEGER      NOT NULL DEFAULT 1,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, resource_key)
);

CREATE TABLE IF NOT EXISTS cost_cache (
    account_id BIGINT        NOT NULL PRIMARY KEY REFERENCES aws_accounts (id) ON DELETE CASCADE,
    role_arn   VARCHAR(2048) NOT NULL,
    content    JSONB         NOT NULL,
    expires_at TIMESTAMPTZ   NOT NULL
);

-- Legacy weekly delivery table. The customer-facing scheduler is
-- account_automation; this table is kept only for schema compatibility.
CREATE TABLE IF NOT EXISTS weekly_deliveries (
    id            BIGSERIAL PRIMARY KEY,
    account_id    BIGINT      NOT NULL REFERENCES aws_accounts (id) ON DELETE CASCADE,
    scan_id       BIGINT      NOT NULL UNIQUE REFERENCES scans (id) ON DELETE CASCADE,
    week_start    DATE        NOT NULL,
    channel       VARCHAR(16) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'pending'
                  CHECK (status IN ('pending', 'running', 'sent', 'failed')),
    error_message TEXT,
    sent_at       TIMESTAMPTZ,
    CONSTRAINT uq_weekly_deliveries_account_week UNIQUE (account_id, week_start)
);
CREATE INDEX IF NOT EXISTS ix_weekly_deliveries_account_id ON weekly_deliveries (account_id);

CREATE TABLE IF NOT EXISTS account_automation (
    account_id        BIGINT        NOT NULL PRIMARY KEY REFERENCES aws_accounts (id) ON DELETE CASCADE,
    enabled           BOOLEAN       NOT NULL DEFAULT FALSE,
    cadence           VARCHAR(8)    NOT NULL DEFAULT 'weekly' CHECK (cadence IN ('daily', 'weekly')),
    weekday           INTEGER       NOT NULL DEFAULT 0,
    hour_utc          INTEGER       NOT NULL DEFAULT 9,
    email_reports     BOOLEAN       NOT NULL DEFAULT FALSE,
    budget_monthly    NUMERIC(14, 2),
    budget_currency   VARCHAR(3)    NOT NULL DEFAULT 'USD',
    change_percent    NUMERIC(7, 2) NOT NULL DEFAULT 20.00,
    minimum_change    NUMERIC(14, 2) NOT NULL DEFAULT 10.00,
    revision          INTEGER       NOT NULL DEFAULT 1,
    next_run_at       TIMESTAMPTZ,
    last_dispatched_at TIMESTAMPTZ,
    CONSTRAINT ck_account_automation_schedule
        CHECK (weekday BETWEEN 0 AND 6 AND hour_utc BETWEEN 0 AND 23)
);
CREATE INDEX IF NOT EXISTS ix_account_automation_next_run_at ON account_automation (next_run_at);

CREATE TABLE IF NOT EXISTS scheduled_runs (
    id                     BIGSERIAL PRIMARY KEY,
    account_id             BIGINT        NOT NULL REFERENCES aws_accounts (id) ON DELETE CASCADE,
    scan_id                BIGINT        UNIQUE REFERENCES scans (id) ON DELETE CASCADE,
    scheduled_for          TIMESTAMPTZ   NOT NULL,
    configuration_revision INTEGER       NOT NULL,
    role_arn               VARCHAR(2048) NOT NULL,
    status                 VARCHAR(16)   NOT NULL DEFAULT 'pending'
                           CHECK (status IN ('pending', 'running', 'completed', 'failed', 'skipped')),
    delivery_status        VARCHAR(16)   NOT NULL DEFAULT 'not_requested'
                           CHECK (delivery_status IN ('not_requested', 'pending', 'sent', 'failed', 'skipped')),
    error_message          TEXT,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at           TIMESTAMPTZ,
    CONSTRAINT uq_scheduled_runs_account_slot UNIQUE (account_id, scheduled_for)
);
CREATE INDEX IF NOT EXISTS ix_scheduled_runs_account_id ON scheduled_runs (account_id);
