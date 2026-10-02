package store

import (
	"context"
	"strings"

	"github.com/jackc/pgx/v5"
)

type AdminFacilityLocation struct {
	ID          string   `json:"id"`
	DisplayName string   `json:"display_name"`
	Address     string   `json:"address"`
	Division    string   `json:"division"`
	District    string   `json:"district"`
	Upazila     string   `json:"upazila"`
	Thana       string   `json:"thana"`
	Latitude    *float64 `json:"latitude"`
	Longitude   *float64 `json:"longitude"`
}

type FacilityAdminUpdate struct {
	ID        string
	Division  string
	District  string
	Upazila   string
	Thana     string
	Latitude  *float64
	Longitude *float64
}

func (s *Store) ListFacilitiesMissingLocation(ctx context.Context, limit int) ([]AdminFacilityLocation, error) {
	rows, err := s.pool.Query(ctx, `
        SELECT id, display_name,
               COALESCE(NULLIF(address_en, ''), NULLIF(address_bn, ''), ''),
               COALESCE(division, ''), COALESCE(district, ''),
               COALESCE(upazila, ''), COALESCE(thana, '')
        FROM healthcare_facilities
        WHERE location IS NULL
        ORDER BY updated_at, display_name, id
        LIMIT $1`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	facilities := make([]AdminFacilityLocation, 0, limit)
	for rows.Next() {
		var facility AdminFacilityLocation
		if err := rows.Scan(
			&facility.ID, &facility.DisplayName, &facility.Address,
			&facility.Division, &facility.District, &facility.Upazila, &facility.Thana,
		); err != nil {
			return nil, err
		}
		facilities = append(facilities, facility)
	}
	return facilities, rows.Err()
}

// UpdateMissingFacilityDetails fills only blank administrative fields and a
// missing location. Existing non-empty values and coordinates are protected.
func (s *Store) UpdateMissingFacilityDetails(ctx context.Context, updates []FacilityAdminUpdate) (int64, int, error) {
	tx, err := s.pool.BeginTx(ctx, pgx.TxOptions{})
	if err != nil {
		return 0, 0, err
	}
	defer tx.Rollback(ctx)

	var updated int64
	skipped := 0
	for _, item := range updates {
		division := strings.TrimSpace(item.Division)
		district := strings.TrimSpace(item.District)
		upazila := strings.TrimSpace(item.Upazila)
		thana := strings.TrimSpace(item.Thana)

		tag, err := tx.Exec(ctx, `
            UPDATE healthcare_facilities
            SET division = CASE
                    WHEN COALESCE(BTRIM(division), '') = '' AND NULLIF(BTRIM($2), '') IS NOT NULL
                    THEN BTRIM($2) ELSE division END,
                district = CASE
                    WHEN COALESCE(BTRIM(district), '') = '' AND NULLIF(BTRIM($3), '') IS NOT NULL
                    THEN BTRIM($3) ELSE district END,
                upazila = CASE
                    WHEN COALESCE(BTRIM(upazila), '') = '' AND NULLIF(BTRIM($4), '') IS NOT NULL
                    THEN BTRIM($4) ELSE upazila END,
                thana = CASE
                    WHEN COALESCE(BTRIM(thana), '') = '' AND NULLIF(BTRIM($5), '') IS NOT NULL
                    THEN BTRIM($5) ELSE thana END,
                location = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL AND $7::double precision IS NOT NULL
                    THEN ST_SetSRID(ST_MakePoint($6, $7), 4326)::geography ELSE location END,
                coordinate_precision = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN 'point' ELSE coordinate_precision END,
                coordinate_confidence = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN 1.0 ELSE coordinate_confidence END,
                coordinate_source = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN 'admin_manual' ELSE coordinate_source END,
                coordinate_provider = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN 'admin_console' ELSE coordinate_provider END,
                coordinate_verified = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN TRUE ELSE coordinate_verified END,
                coordinate_verified_at = CASE
                    WHEN location IS NULL AND $6::double precision IS NOT NULL THEN now() ELSE coordinate_verified_at END,
                updated_at = now()
            WHERE id = $1 AND (
                (COALESCE(BTRIM(division), '') = '' AND NULLIF(BTRIM($2), '') IS NOT NULL) OR
                (COALESCE(BTRIM(district), '') = '' AND NULLIF(BTRIM($3), '') IS NOT NULL) OR
                (COALESCE(BTRIM(upazila), '') = '' AND NULLIF(BTRIM($4), '') IS NOT NULL) OR
                (COALESCE(BTRIM(thana), '') = '' AND NULLIF(BTRIM($5), '') IS NOT NULL) OR
                (location IS NULL AND $6::double precision IS NOT NULL AND $7::double precision IS NOT NULL)
            )`, item.ID, division, district, upazila, thana, item.Longitude, item.Latitude)
		if err != nil {
			return 0, 0, err
		}
		if tag.RowsAffected() == 0 {
			skipped++
		} else {
			updated += tag.RowsAffected()
		}
	}
	if err := tx.Commit(ctx); err != nil {
		return 0, 0, err
	}
	return updated, skipped, nil
}
