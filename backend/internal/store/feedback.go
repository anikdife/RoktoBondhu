package store

import (
	"context"
	"errors"

	"github.com/jackc/pgx/v5"
)

var ErrFeedbackAlreadySubmitted = errors.New("feedback has already been submitted for this interaction")

type InteractionFeedbackInput struct {
	Respectful           bool
	CommunicatedClearly  bool
	Reliable             bool
	WouldInteractAgain   bool
	PrivateSafetyConcern bool
}

func trustLabel(ratingsReceived, positiveRatings int) string {
	if ratingsReceived < 3 {
		return "Limited feedback"
	}
	ratio := float64(positiveRatings) / float64(ratingsReceived)
	switch {
	case ratio >= 0.8:
		return "Highly trusted"
	case ratio >= 0.6:
		return "Trusted"
	default:
		return "Building trust"
	}
}

func (s *Store) loadFeedbackState(ctx context.Context, state *MatchState, requestID, actorID string, peerID *string) error {
	if peerID == nil {
		return nil
	}
	if err := s.pool.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM interaction_feedback
			WHERE request_id = $1 AND reviewer_id = $2
		)`, requestID, actorID).Scan(&state.FeedbackSubmitted); err != nil {
		return err
	}
	if err := s.pool.QueryRow(ctx, `
		SELECT
			(SELECT count(*) FROM blood_requests
			 WHERE status = 'COMPLETED'
			   AND (creator_user_id = $1 OR matched_donor_id = $1)),
			count(*),
			count(*) FILTER (
				WHERE respectful AND communicated_clearly AND reliable AND would_interact_again
			)
		FROM interaction_feedback
		WHERE reviewee_id = $1`, *peerID).Scan(
		&state.PeerCompletedInteractions,
		&state.PeerRatingsReceived,
		&state.PeerPositiveRatings,
	); err != nil {
		return err
	}
	state.PeerTrustLabel = trustLabel(state.PeerRatingsReceived, state.PeerPositiveRatings)
	return nil
}

func (s *Store) SubmitInteractionFeedback(ctx context.Context, requestID, reviewerID string, input InteractionFeedbackInput) (*MatchState, error) {
	tx, err := s.pool.BeginTx(ctx, pgx.TxOptions{})
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	var creatorID, matchedID *string
	var status string
	if err := tx.QueryRow(ctx, `
		SELECT creator_user_id, matched_donor_id, status
		FROM blood_requests WHERE id = $1 FOR UPDATE`, requestID,
	).Scan(&creatorID, &matchedID, &status); errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	} else if err != nil {
		return nil, err
	}
	role, err := matchRole(reviewerID, creatorID, matchedID)
	if err != nil || status != "COMPLETED" {
		return nil, ErrNotEligible
	}
	var revieweeID *string
	if role == "donor" {
		revieweeID = creatorID
	} else {
		revieweeID = matchedID
	}
	if revieweeID == nil || *revieweeID == reviewerID {
		return nil, ErrNotEligible
	}
	var exists bool
	if err := tx.QueryRow(ctx, `
		SELECT EXISTS(SELECT 1 FROM interaction_feedback WHERE request_id = $1 AND reviewer_id = $2)`,
		requestID, reviewerID).Scan(&exists); err != nil {
		return nil, err
	}
	if exists {
		return nil, ErrFeedbackAlreadySubmitted
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO interaction_feedback (
			request_id, reviewer_id, reviewee_id, reviewer_role,
			respectful, communicated_clearly, reliable, would_interact_again,
			private_safety_concern
		) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)`,
		requestID, reviewerID, *revieweeID, role,
		input.Respectful, input.CommunicatedClearly, input.Reliable,
		input.WouldInteractAgain, input.PrivateSafetyConcern)
	if err != nil {
		return nil, err
	}
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return s.MatchState(ctx, requestID, reviewerID)
}
