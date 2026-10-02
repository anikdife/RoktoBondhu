-- Rokto-Bondhu initial schema
-- This file is mounted into /docker-entrypoint-initdb.d/ by docker-compose,
-- so the postgis image runs it automatically on the FIRST boot of a fresh
-- postgres_data volume only. If you change this file after the DB has been
-- initialized once, you need a real migration tool (e.g. golang-migrate) --
-- this bootstrap approach is intentionally simple for the MVP phase.

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS postgis;

-- Every user is a "donor" record: everyone can both donate and request,
-- per the unified-role design (see roadmap doc, Phase 4 / multi-role profile).
CREATE TABLE donors (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name       VARCHAR(100) NOT NULL,
    phone_number    VARCHAR(15) UNIQUE NOT NULL, -- E.164, e.g. +8801XXXXXXXXX
    blood_group     VARCHAR(5) NOT NULL,          -- A+, O-, AB+, etc.
    last_donated_at TIMESTAMPTZ,
    is_available    BOOLEAN NOT NULL DEFAULT TRUE,
    fcm_token       TEXT,
    location        GEOGRAPHY(POINT, 4326),
    donation_count  INT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_donors_location    ON donors USING GIST (location);
CREATE INDEX idx_donors_blood_group ON donors (blood_group);
CREATE INDEX idx_donors_available   ON donors (is_available);

-- Active / historical blood requests.
CREATE TABLE blood_requests (
    id                        UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    -- Who created the post inside the app. Nullable because requests
    -- ingested from the external Google Form / Facebook webhook (Phase 7-8
    -- of the roadmap) have no authenticated app user behind them yet.
    creator_user_id           UUID REFERENCES donors(id),

    -- Contact numbers. requester_phone is whoever created the request
    -- (self or proxy-submitter); hospital_attendant_phone is the person
    -- physically at the bedside when it's a proxy request.
    requester_phone           VARCHAR(15) NOT NULL,
    is_proxy_request          BOOLEAN NOT NULL DEFAULT FALSE,
    patient_name              VARCHAR(100),
    hospital_attendant_phone  VARCHAR(15),

    hospital_name             TEXT NOT NULL,
    blood_group                VARCHAR(5) NOT NULL,
    bags_needed                INT NOT NULL DEFAULT 1,
    requisition_proof_url      TEXT,
    location                   GEOGRAPHY(POINT, 4326) NOT NULL,

    status                     VARCHAR(20) NOT NULL DEFAULT 'PENDING',
        -- PENDING, MATCHED, COMPLETED, EXPIRED, CANCELLED
    matched_donor_id            UUID REFERENCES donors(id),

    source                      VARCHAR(20) NOT NULL DEFAULT 'APP',
        -- APP, EXTERNAL_FORM

    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_app_requests_have_creator
        CHECK (source <> 'APP' OR creator_user_id IS NOT NULL)
);

CREATE INDEX idx_requests_location ON blood_requests USING GIST (location);
CREATE INDEX idx_requests_status   ON blood_requests (status);
CREATE INDEX idx_requests_creator  ON blood_requests (creator_user_id);

-- Tracks the Twilio Proxy masked-calling session tied to a match, so we can
-- close it (and kill the masked number pairing) the moment "Mark as
-- Completed" is tapped, per the privacy requirement in the design doc.
CREATE TABLE proxy_sessions (
    id                          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id                  UUID NOT NULL REFERENCES blood_requests(id),
    donor_id                    UUID NOT NULL REFERENCES donors(id),
    twilio_proxy_session_sid    TEXT,
    status                      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, CLOSED
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at                   TIMESTAMPTZ
);

CREATE INDEX idx_proxy_sessions_request ON proxy_sessions (request_id);
