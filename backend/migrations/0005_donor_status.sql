-- Donor-discretion status updates ("Nearby" / "On the way" / "Still far" +
-- an optional ETA) shown to the receiver once both sides are connected for
-- donation. Entirely donor-initiated -- nothing here is written unless the
-- donor explicitly sends an update.
ALTER TABLE blood_requests
    ADD COLUMN IF NOT EXISTS donor_status_message TEXT,
    ADD COLUMN IF NOT EXISTS donor_status_eta_minutes INTEGER,
    ADD COLUMN IF NOT EXISTS donor_status_updated_at TIMESTAMPTZ;
