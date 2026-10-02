ALTER TABLE unlisted_facility_candidates
    ADD COLUMN IF NOT EXISTS normalized_name TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS confirmation_count INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS source_counts JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS canonical_facility_id TEXT REFERENCES healthcare_facilities(id),
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reviewed_by TEXT,
    ADD COLUMN IF NOT EXISTS rejection_reason TEXT NOT NULL DEFAULT '';

UPDATE unlisted_facility_candidates
SET normalized_name = lower(regexp_replace(btrim(display_name), '[^[:alnum:]]+', ' ', 'g')),
    source_counts = jsonb_build_object(location_source, confirmation_count)
WHERE normalized_name = '' OR source_counts = '{}'::jsonb;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_unlisted_facility_candidate_status'
          AND conrelid = 'unlisted_facility_candidates'::regclass
    ) THEN
        ALTER TABLE unlisted_facility_candidates
            ADD CONSTRAINT chk_unlisted_facility_candidate_status
            CHECK (status IN ('pending_review', 'approved_new', 'matched_existing', 'rejected'))
            NOT VALID;
    END IF;
END $$;

ALTER TABLE unlisted_facility_candidates
    VALIDATE CONSTRAINT chk_unlisted_facility_candidate_status;

CREATE INDEX IF NOT EXISTS idx_unlisted_facility_candidates_review_queue
    ON unlisted_facility_candidates(status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_unlisted_facility_candidates_normalized_name
    ON unlisted_facility_candidates(normalized_name);
