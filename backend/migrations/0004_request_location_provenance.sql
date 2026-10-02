CREATE TABLE IF NOT EXISTS unlisted_facility_candidates (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), submitted_by_user_id UUID REFERENCES donors(id),
 display_name TEXT NOT NULL, address TEXT NOT NULL DEFAULT '', division TEXT NOT NULL DEFAULT '',
 district TEXT NOT NULL DEFAULT '', upazila TEXT NOT NULL DEFAULT '', thana TEXT NOT NULL DEFAULT '',
 location GEOGRAPHY(POINT,4326) NOT NULL, location_source VARCHAR(40) NOT NULL,
 provider VARCHAR(40) NOT NULL DEFAULT 'manual', provider_reference TEXT NOT NULL DEFAULT '',
 status VARCHAR(30) NOT NULL DEFAULT 'pending_review', created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_unlisted_facility_candidates_location ON unlisted_facility_candidates USING GIST(location);
CREATE TABLE IF NOT EXISTS request_location_metadata (
 request_id UUID PRIMARY KEY REFERENCES blood_requests(id) ON DELETE CASCADE,
 facility_id TEXT REFERENCES healthcare_facilities(id), unlisted_candidate_id UUID REFERENCES unlisted_facility_candidates(id),
 location_source VARCHAR(40) NOT NULL, location_precision VARCHAR(30) NOT NULL, location_label TEXT NOT NULL DEFAULT '', created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT chk_request_location_source CHECK(location_source IN ('facility_database','osm_user_selected','device_gps_confirmed','manual_map_pin','administrative_area_approximation')),
 CONSTRAINT chk_request_location_precision CHECK(location_precision IN ('exact','nearby','approximate'))
);
