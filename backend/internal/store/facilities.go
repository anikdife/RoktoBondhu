package store

import "context"

type FacilitySearchResult struct {
	ID            string   `json:"id"`
	DisplayName   string   `json:"display_name"`
	Address       *string  `json:"address"`
	District      *string  `json:"district"`
	Upazila       *string  `json:"upazila"`
	Thana         *string  `json:"thana"`
	FacilityTypes []string `json:"facility_types"`
	Latitude      *float64 `json:"latitude"`
	Longitude     *float64 `json:"longitude"`
}

type FacilityAreaResult struct {
	Label                  string  `json:"label"`
	District               string  `json:"district"`
	Upazila                string  `json:"upazila"`
	Thana                  string  `json:"thana"`
	RepresentativeID       string  `json:"representative_facility_id"`
	RepresentativeHospital string  `json:"representative_hospital"`
	Latitude               float64 `json:"latitude"`
	Longitude              float64 `json:"longitude"`
}

func (s *Store) SearchFacilities(ctx context.Context, query string, limit int) ([]FacilitySearchResult, error) {
	rows, err := s.pool.Query(ctx, `
        SELECT id, display_name, COALESCE(address_en, address_bn), district,
               upazila, thana, facility_types,
               ST_Y(location::geometry), ST_X(location::geometry)
        FROM healthcare_facilities
        WHERE normalized_search_text ILIKE '%' || $1 || '%'
        ORDER BY
            CASE
                WHEN lower(display_name) = lower($1) THEN 0
                WHEN lower(display_name) LIKE lower($1) || '%' THEN 1
                WHEN lower(display_name) LIKE '% ' || lower($1) || '%' THEN 2
                ELSE 3
            END,
            CASE WHEN facility_types && ARRAY[
                'blood_bank','hospital','medical_college_hospital','district_hospital',
                'specialized_hospital','general_hospital','private_hospital'
            ] THEN 0 ELSE 1 END,
            similarity(lower(display_name), lower($1)) DESC,
            display_name
        LIMIT $2`, query, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	results := make([]FacilitySearchResult, 0, limit)
	for rows.Next() {
		var facility FacilitySearchResult
		if err := rows.Scan(
			&facility.ID, &facility.DisplayName, &facility.Address,
			&facility.District, &facility.Upazila, &facility.Thana,
			&facility.FacilityTypes, &facility.Latitude, &facility.Longitude,
		); err != nil {
			return nil, err
		}
		results = append(results, facility)
	}
	return results, rows.Err()
}

// SearchFacilityAreas returns distinct thana/upazila suggestions backed by a
// real geocoded hospital. The representative hospital coordinate provides a
// conservative approximate matching point when the requester knows only the
// administrative area, never the hospital's exact location.
func (s *Store) SearchFacilityAreas(ctx context.Context, query string, limit int) ([]FacilityAreaResult, error) {
	rows, err := s.pool.Query(ctx, `
		WITH candidates AS (
			SELECT id, display_name, COALESCE(district, '') AS district,
			       COALESCE(upazila, '') AS upazila, COALESCE(thana, '') AS thana,
			       COALESCE(NULLIF(thana, ''), NULLIF(upazila, ''), NULLIF(district, '')) AS area_name,
			       ST_Y(location::geometry) AS latitude,
			       ST_X(location::geometry) AS longitude,
			       facility_types,
			       CASE
			         WHEN lower(COALESCE(NULLIF(thana, ''), NULLIF(upazila, ''), NULLIF(district, ''))) = lower($1) THEN 0
			         WHEN lower(COALESCE(NULLIF(thana, ''), NULLIF(upazila, ''), NULLIF(district, ''))) LIKE lower($1) || '%' THEN 1
			         WHEN lower(COALESCE(thana, '')) LIKE '%' || lower($1) || '%'
			           OR lower(COALESCE(upazila, '')) LIKE '%' || lower($1) || '%' THEN 2
			         ELSE 3
			       END AS match_rank
			FROM healthcare_facilities
			WHERE location IS NOT NULL
			  AND COALESCE(NULLIF(thana, ''), NULLIF(upazila, ''), NULLIF(district, '')) IS NOT NULL
			  AND (thana ILIKE '%' || $1 || '%' OR upazila ILIKE '%' || $1 || '%'
			       OR district ILIKE '%' || $1 || '%' OR normalized_search_text ILIKE '%' || $1 || '%')
		), ranked AS (
			SELECT *, row_number() OVER (
				PARTITION BY lower(area_name), lower(district)
				ORDER BY match_rank,
				         CASE WHEN facility_types && ARRAY['hospital','medical_college_hospital','district_hospital','general_hospital','private_hospital'] THEN 0 ELSE 1 END,
				         display_name
			) AS representative_rank
			FROM candidates
		)
		SELECT area_name || CASE WHEN district <> '' AND lower(district) <> lower(area_name)
		                         THEN ', ' || district ELSE '' END AS label,
		       district, upazila, thana, id, display_name, latitude, longitude
		FROM ranked
		WHERE representative_rank = 1
		ORDER BY match_rank, lower(area_name), lower(district)
		LIMIT $2
	`, query, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	results := make([]FacilityAreaResult, 0, limit)
	for rows.Next() {
		var item FacilityAreaResult
		if err := rows.Scan(&item.Label, &item.District, &item.Upazila, &item.Thana,
			&item.RepresentativeID, &item.RepresentativeHospital, &item.Latitude, &item.Longitude); err != nil {
			return nil, err
		}
		results = append(results, item)
	}
	return results, rows.Err()
}
