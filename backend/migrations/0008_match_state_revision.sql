-- Monotonic version used by FCM refresh signals. Clients still fetch the
-- authoritative state; the revision only rejects duplicate/out-of-order hints.
ALTER TABLE blood_requests
    ADD COLUMN IF NOT EXISTS state_revision BIGINT NOT NULL DEFAULT 0;