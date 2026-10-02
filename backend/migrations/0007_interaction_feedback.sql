CREATE TABLE IF NOT EXISTS interaction_feedback (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id UUID NOT NULL REFERENCES blood_requests(id) ON DELETE CASCADE,
    reviewer_id UUID NOT NULL REFERENCES donors(id) ON DELETE CASCADE,
    reviewee_id UUID NOT NULL REFERENCES donors(id) ON DELETE CASCADE,
    reviewer_role TEXT NOT NULL,
    respectful BOOLEAN NOT NULL,
    communicated_clearly BOOLEAN NOT NULL,
    reliable BOOLEAN NOT NULL,
    would_interact_again BOOLEAN NOT NULL,
    private_safety_concern BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_interaction_feedback_role CHECK (reviewer_role IN ('donor', 'receiver')),
    CONSTRAINT chk_interaction_feedback_distinct_users CHECK (reviewer_id <> reviewee_id),
    UNIQUE (request_id, reviewer_id)
);

CREATE INDEX IF NOT EXISTS idx_interaction_feedback_reviewee
    ON interaction_feedback(reviewee_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_interaction_feedback_safety_queue
    ON interaction_feedback(created_at DESC)
    WHERE private_safety_concern = TRUE;