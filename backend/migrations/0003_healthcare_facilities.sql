CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE IF NOT EXISTS healthcare_facilities (
    id TEXT PRIMARY KEY,
    parent_organization_id TEXT REFERENCES healthcare_facilities(id),
    display_name TEXT NOT NULL,
    official_name_en TEXT,
    official_name_bn TEXT,
    short_name TEXT,
    aliases_en TEXT[] NOT NULL DEFAULT '{}',
    aliases_bn TEXT[] NOT NULL DEFAULT '{}',
    ownership TEXT,
    facility_types TEXT[] NOT NULL DEFAULT '{}',
    division TEXT,
    district TEXT,
    upazila TEXT,
    thana TEXT,
    area TEXT,
    address_en TEXT,
    address_bn TEXT,
    postal_code TEXT,
    location GEOGRAPHY(POINT, 4326),
    coordinate_precision TEXT,
    coordinate_confidence DOUBLE PRECISION,
    coordinate_source TEXT,
    coordinate_provider TEXT,
    coordinate_provider_ref TEXT,
    coordinate_verified BOOLEAN NOT NULL DEFAULT FALSE,
    coordinate_verified_at TIMESTAMPTZ,
    operational_status TEXT NOT NULL DEFAULT 'unknown',
    identity_status TEXT NOT NULL DEFAULT 'source_imported',
    licence_status TEXT NOT NULL DEFAULT 'unverified',
    normalized_search_text TEXT NOT NULL,
    source_record JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS facility_registrations (
    id BIGSERIAL PRIMARY KEY,
    facility_id TEXT NOT NULL REFERENCES healthcare_facilities(id) ON DELETE CASCADE,
    authority TEXT NOT NULL,
    registration_number TEXT NOT NULL,
    registered_activity TEXT,
    category TEXT,
    registration_status TEXT,
    issued_at DATE,
    valid_until DATE,
    last_checked_at TIMESTAMPTZ,
    source_id TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    UNIQUE (authority, registration_number)
);

CREATE TABLE IF NOT EXISTS facility_location_candidates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    facility_id TEXT NOT NULL REFERENCES healthcare_facilities(id) ON DELETE CASCADE,
    location GEOGRAPHY(POINT, 4326) NOT NULL,
    precision TEXT,
    confidence DOUBLE PRECISION,
    provider TEXT,
    provider_reference TEXT,
    query_used TEXT,
    matched_address TEXT,
    submitted_by_user_id UUID REFERENCES donors(id),
    confirmation_count INTEGER NOT NULL DEFAULT 1,
    status TEXT NOT NULL DEFAULT 'candidate',
    manually_verified BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reviewed_at TIMESTAMPTZ,
    reviewed_by UUID REFERENCES donors(id),
    CONSTRAINT chk_facility_location_candidate_status CHECK (
        status IN ('candidate','community_confirmed','admin_verified','rejected','disputed')
    )
);

CREATE INDEX IF NOT EXISTS idx_healthcare_facilities_location ON healthcare_facilities USING GIST (location);
CREATE INDEX IF NOT EXISTS idx_healthcare_facilities_types ON healthcare_facilities USING GIN (facility_types);
CREATE INDEX IF NOT EXISTS idx_healthcare_facilities_district ON healthcare_facilities (district);
CREATE INDEX IF NOT EXISTS idx_healthcare_facilities_upazila ON healthcare_facilities (upazila);
CREATE INDEX IF NOT EXISTS idx_healthcare_facilities_search_trgm ON healthcare_facilities USING GIN (normalized_search_text gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_facility_registrations_facility ON facility_registrations (facility_id);
CREATE INDEX IF NOT EXISTS idx_facility_location_candidates_facility ON facility_location_candidates (facility_id);
CREATE INDEX IF NOT EXISTS idx_facility_location_candidates_location ON facility_location_candidates USING GIST (location);
