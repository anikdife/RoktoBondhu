-- Two-party donation confirmation. Nullable timestamps preserve existing rows
-- and also provide an auditable ordering without exposing either participant.
ALTER TABLE blood_requests
    ADD COLUMN IF NOT EXISTS donor_agreed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS donor_completed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS receiver_completed_at TIMESTAMPTZ;

