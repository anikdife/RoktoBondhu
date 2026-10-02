package store

import (
	"context"

	"rokto-bondhu-backend/internal/models"
)

// ListActiveMatchesForDonor returns unfinished, non-stale matches assigned to
// the donor. This is the server-backed recovery source after process death or
// a full device restart; pending nearby feeds intentionally exclude matches.
func (s *Store) ListActiveMatchesForDonor(ctx context.Context, donorID string) ([]models.BloodRequest, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+requestColumns+`
		FROM blood_requests
		WHERE matched_donor_id = $1
		  AND status = 'MATCHED'
		  AND updated_at > now() - INTERVAL '12 hours'
		ORDER BY updated_at DESC
		LIMIT 10`, donorID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	matches := make([]models.BloodRequest, 0, 2)
	for rows.Next() {
		request, err := scanRequest(rows)
		if err != nil {
			return nil, err
		}
		matches = append(matches, *request)
	}
	return matches, rows.Err()
}
