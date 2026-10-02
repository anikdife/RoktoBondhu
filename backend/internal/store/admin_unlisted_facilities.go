package store

import (
	"context"
	"encoding/json"
	"errors"
	"math"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
)

var ErrCandidateAlreadyReviewed = errors.New("facility candidate has already been reviewed")

type AdminUnlistedFacilityCandidate struct {
	ID                 string         `json:"id"`
	DisplayName        string         `json:"display_name"`
	Address            string         `json:"address"`
	Division           string         `json:"division"`
	District           string         `json:"district"`
	Upazila            string         `json:"upazila"`
	Thana              string         `json:"thana"`
	Latitude           float64        `json:"latitude"`
	Longitude          float64        `json:"longitude"`
	LocationSource     string         `json:"location_source"`
	Provider           string         `json:"provider"`
	ProviderReference  string         `json:"provider_reference"`
	ConfirmationCount  int            `json:"confirmation_count"`
	SourceCounts       map[string]int `json:"source_counts"`
	Confidence         float64        `json:"confidence"`
	LinkedRequestCount int            `json:"linked_request_count"`
	Status             string         `json:"status"`
	CreatedAt          time.Time      `json:"created_at"`
	UpdatedAt          time.Time      `json:"updated_at"`
}

type AdminFacilityCandidateReview struct {
	Action          string
	FacilityID      string
	DisplayName     string
	Address         string
	Division        string
	District        string
	Upazila         string
	Thana           string
	Latitude        float64
	Longitude       float64
	RejectionReason string
	ReviewedBy      string
}

type AdminFacilityCandidateReviewResult struct {
	CandidateID string `json:"candidate_id"`
	Status      string `json:"status"`
	FacilityID  string `json:"facility_id,omitempty"`
}

func (s *Store) ListUnlistedFacilityCandidates(ctx context.Context, status string, limit int) ([]AdminUnlistedFacilityCandidate, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT c.id, c.display_name, c.address, c.division, c.district,
		       c.upazila, c.thana, ST_Y(c.location::geometry), ST_X(c.location::geometry),
		       c.location_source, c.provider, c.provider_reference,
		       c.confirmation_count, c.source_counts, c.status, c.created_at, c.updated_at,
		       count(m.request_id)
		FROM unlisted_facility_candidates c
		LEFT JOIN request_location_metadata m ON m.unlisted_candidate_id = c.id
		WHERE c.status = $1
		GROUP BY c.id
		ORDER BY c.confirmation_count DESC, c.updated_at DESC
		LIMIT $2`, status, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]AdminUnlistedFacilityCandidate, 0, limit)
	for rows.Next() {
		var item AdminUnlistedFacilityCandidate
		var sourceCounts []byte
		if err := rows.Scan(
			&item.ID, &item.DisplayName, &item.Address, &item.Division, &item.District,
			&item.Upazila, &item.Thana, &item.Latitude, &item.Longitude,
			&item.LocationSource, &item.Provider, &item.ProviderReference,
			&item.ConfirmationCount, &sourceCounts, &item.Status, &item.CreatedAt,
			&item.UpdatedAt, &item.LinkedRequestCount,
		); err != nil {
			return nil, err
		}
		item.SourceCounts = map[string]int{}
		if len(sourceCounts) > 0 {
			if err := json.Unmarshal(sourceCounts, &item.SourceCounts); err != nil {
				return nil, err
			}
		}
		item.Confidence = candidateConfidence(item.SourceCounts, item.ConfirmationCount)
		items = append(items, item)
	}
	return items, rows.Err()
}

func candidateConfidence(sourceCounts map[string]int, confirmations int) float64 {
	base := 0.25
	weights := map[string]float64{
		"facility_database":                 0.95,
		"device_gps_confirmed":              0.70,
		"osm_user_selected":                 0.60,
		"manual_map_pin":                    0.35,
		"administrative_area_approximation": 0.25,
	}
	for source, count := range sourceCounts {
		if count > 0 && weights[source] > base {
			base = weights[source]
		}
	}
	return math.Min(0.98, base+float64(max(confirmations-1, 0))*0.08)
}
func (s *Store) ReviewUnlistedFacilityCandidate(ctx context.Context, candidateID string, review AdminFacilityCandidateReview) (*AdminFacilityCandidateReviewResult, error) {
	tx, err := s.pool.BeginTx(ctx, pgx.TxOptions{})
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	var currentStatus, provider, providerReference string
	err = tx.QueryRow(ctx, `
		SELECT status, provider, provider_reference
		FROM unlisted_facility_candidates WHERE id = $1 FOR UPDATE`, candidateID,
	).Scan(&currentStatus, &provider, &providerReference)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	if currentStatus != "pending_review" {
		return nil, ErrCandidateAlreadyReviewed
	}

	result := &AdminFacilityCandidateReviewResult{CandidateID: candidateID}
	var nextStatus string
	switch review.Action {
	case "approve_new":
		err = tx.QueryRow(ctx, `
			INSERT INTO healthcare_facilities (
				id, display_name, address_en, division, district, upazila, thana,
				location, coordinate_precision, coordinate_confidence,
				coordinate_source, coordinate_provider, coordinate_provider_ref,
				coordinate_verified, coordinate_verified_at, identity_status,
				normalized_search_text, source_record
			) VALUES (
				'community_' || replace(gen_random_uuid()::text, '-', ''),
				$1, NULLIF($2, ''), NULLIF($3, ''), NULLIF($4, ''), NULLIF($5, ''), NULLIF($6, ''),
				ST_SetSRID(ST_MakePoint($7, $8), 4326)::geography,
				'point', 1.0, 'admin_verified_candidate', $9, NULLIF($10, ''),
				TRUE, now(), 'admin_verified',
				lower(concat_ws(' ', $1, $2, $3, $4, $5, $6)),
				jsonb_build_object('source', 'unlisted_facility_candidate', 'candidate_id', $11)
			) RETURNING id`,
			review.DisplayName, review.Address, review.Division, review.District,
			review.Upazila, review.Thana, review.Longitude, review.Latitude,
			provider, providerReference, candidateID,
		).Scan(&result.FacilityID)
		nextStatus = "approved_new"
	case "match_existing":
		result.FacilityID = review.FacilityID
		tag, updateErr := tx.Exec(ctx, `
			UPDATE healthcare_facilities
			SET display_name = $2,
			    address_en = NULLIF($3, ''), division = NULLIF($4, ''),
			    district = NULLIF($5, ''), upazila = NULLIF($6, ''), thana = NULLIF($7, ''),
			    location = ST_SetSRID(ST_MakePoint($8, $9), 4326)::geography,
			    coordinate_precision = 'point', coordinate_confidence = 1.0,
			    coordinate_source = 'admin_verified_candidate', coordinate_provider = $10,
			    coordinate_provider_ref = NULLIF($11, ''), coordinate_verified = TRUE,
			    coordinate_verified_at = now(),
			    normalized_search_text = lower(concat_ws(' ', $2, $3, $4, $5, $6, $7,
			        official_name_en, official_name_bn, short_name,
			        array_to_string(aliases_en, ' '), array_to_string(aliases_bn, ' '))),
			    updated_at = now()
			WHERE id = $1`,
			review.FacilityID, review.DisplayName, review.Address, review.Division,
			review.District, review.Upazila, review.Thana, review.Longitude,
			review.Latitude, provider, providerReference)
		if updateErr != nil {
			return nil, updateErr
		}
		if tag.RowsAffected() == 0 {
			return nil, ErrNotFound
		}
		nextStatus = "matched_existing"
	case "reject":
		nextStatus = "rejected"
	default:
		return nil, errors.New("unsupported facility candidate review action")
	}
	if err != nil {
		return nil, err
	}

	_, err = tx.Exec(ctx, `
		UPDATE unlisted_facility_candidates
		SET display_name = $2, address = $3, division = $4, district = $5,
		    upazila = $6, thana = $7,
		    location = ST_SetSRID(ST_MakePoint($8, $9), 4326)::geography,
		    normalized_name = lower(regexp_replace(btrim($2), '[^[:alnum:]]+', ' ', 'g')),
		    status = $10, canonical_facility_id = NULLIF($11, ''),
		    rejection_reason = $12, reviewed_at = now(), reviewed_by = $13,
		    updated_at = now()
		WHERE id = $1`,
		candidateID, strings.TrimSpace(review.DisplayName), strings.TrimSpace(review.Address),
		strings.TrimSpace(review.Division), strings.TrimSpace(review.District),
		strings.TrimSpace(review.Upazila), strings.TrimSpace(review.Thana),
		review.Longitude, review.Latitude, nextStatus, result.FacilityID,
		strings.TrimSpace(review.RejectionReason), review.ReviewedBy)
	if err != nil {
		return nil, err
	}

	if result.FacilityID != "" {
		_, err = tx.Exec(ctx, `
			UPDATE request_location_metadata
			SET facility_id = $2
			WHERE unlisted_candidate_id = $1`, candidateID, result.FacilityID)
		if err != nil {
			return nil, err
		}
	}
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	result.Status = nextStatus
	return result, nil
}
