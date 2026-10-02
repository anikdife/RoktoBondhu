// Package store is the only place in the app that talks SQL. Handlers call
// these methods and never touch pgx directly.
package store

import (
	"context"
	"errors"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"rokto-bondhu-backend/internal/models"
)

var (
	ErrNotFound           = errors.New("not found")
	ErrConflict           = errors.New("request was already matched by someone else")
	ErrSelfMatch          = errors.New("you cannot accept your own blood request")
	ErrNotEligible        = errors.New("request is not in a state that allows this action")
	ErrActiveRequestLimit = errors.New("maximum of two active blood requests reached")
	ErrExpired            = errors.New("blood request has expired")
)

type Store struct {
	pool *pgxpool.Pool
}

func New(pool *pgxpool.Pool) *Store {
	return &Store{pool: pool}
}

// rowScanner is satisfied by both pgx.Row (QueryRow) and pgx.Rows (Query),
// so the two scan helpers below can be reused for single-row and
// multi-row queries.
type rowScanner interface {
	Scan(dest ...any) error
}

const donorColumns = `
	id, full_name, phone_number, blood_group, last_donated_at, is_available,
	ST_Y(location::geometry), ST_X(location::geometry), donation_count, created_at, fcm_token
`

func scanDonor(r rowScanner) (*models.Donor, error) {
	var d models.Donor
	if err := r.Scan(
		&d.ID, &d.FullName, &d.PhoneNumber, &d.BloodGroup, &d.LastDonatedAt, &d.IsAvailable,
		&d.Lat, &d.Lng, &d.DonationCount, &d.CreatedAt, &d.FCMToken,
	); err != nil {
		return nil, err
	}
	return &d, nil
}

// UpsertDonorByPhone registers a new donor or updates an existing one keyed
// by phone number (the phone number is the verified identity coming out of
// the Firebase ID token, so it's the natural unique key).
func (s *Store) UpsertDonorByPhone(ctx context.Context, phone, fullName, bloodGroup string, lat, lng float64, fcmToken string) (*models.Donor, error) {
	row := s.pool.QueryRow(ctx, `
		INSERT INTO donors (full_name, phone_number, blood_group, location, fcm_token)
		VALUES ($1, $2, $3, ST_SetSRID(ST_MakePoint($4, $5), 4326)::geography, $6)
		ON CONFLICT (phone_number) DO UPDATE SET
			full_name  = EXCLUDED.full_name,
			blood_group = EXCLUDED.blood_group,
			location    = EXCLUDED.location,
			fcm_token   = EXCLUDED.fcm_token,
			updated_at  = now()
		RETURNING `+donorColumns,
		fullName, phone, bloodGroup, lng, lat, fcmToken,
	)
	return scanDonor(row)
}

func (s *Store) GetDonorByPhone(ctx context.Context, phone string) (*models.Donor, error) {
	row := s.pool.QueryRow(ctx, `SELECT `+donorColumns+` FROM donors WHERE phone_number = $1`, phone)
	d, err := scanDonor(row)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	return d, err
}

func (s *Store) GetDonorByID(ctx context.Context, id string) (*models.Donor, error) {
	row := s.pool.QueryRow(ctx, `SELECT `+donorColumns+` FROM donors WHERE id = $1`, id)
	d, err := scanDonor(row)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	return d, err
}

// UpdateDonorStatus is called every time the donor toggles availability in
// the app. The client always resends current GPS + FCM token at the same
// time, so there's no need for a dynamic partial-update query.
func (s *Store) UpdateDonorStatus(ctx context.Context, donorID string, isAvailable bool, lat, lng float64, fcmToken string) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE donors
		SET is_available = $1,
			location     = ST_SetSRID(ST_MakePoint($2, $3), 4326)::geography,
			fcm_token    = $4,
			updated_at   = now()
		WHERE id = $5
	`, isAvailable, lng, lat, fcmToken, donorID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return ErrNotFound
	}
	return nil
}

// UpdateDonorLocation refreshes matching coordinates and the current FCM
// token without changing the donor's availability selection.
func (s *Store) UpdateDonorLocation(ctx context.Context, donorID string, lat, lng float64, fcmToken string) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE donors
		SET location = ST_SetSRID(ST_MakePoint($1, $2), 4326)::geography,
			fcm_token = CASE WHEN $3 = '' THEN fcm_token ELSE $3 END,
			updated_at = now()
		WHERE id = $4
	`, lng, lat, fcmToken, donorID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return ErrNotFound
	}
	return nil
}

func (s *Store) UpdateDonorFCMToken(ctx context.Context, donorID, fcmToken string) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE donors SET fcm_token = $1, updated_at = now() WHERE id = $2
	`, fcmToken, donorID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return ErrNotFound
	}
	return nil
}

const requestColumns = `
	id, creator_user_id, requester_phone, is_proxy_request, patient_name,
	hospital_attendant_phone, hospital_name, blood_group, bags_needed,
	requisition_proof_url, ST_Y(location::geometry), ST_X(location::geometry),
	status, matched_donor_id, source, created_at, updated_at
`

const (
	pendingRequestLifetime = 2 * time.Hour
	matchedRequestLifetime = 12 * time.Hour
)

func setRequestExpiry(req *models.BloodRequest) {
	switch req.Status {
	case models.RequestStatusPending:
		req.ExpiresAt = req.UpdatedAt.Add(pendingRequestLifetime)
	case models.RequestStatusMatched:
		req.ExpiresAt = req.UpdatedAt.Add(matchedRequestLifetime)
	default:
		req.ExpiresAt = req.UpdatedAt
	}
}

func scanRequest(r rowScanner) (*models.BloodRequest, error) {
	var req models.BloodRequest
	if err := r.Scan(
		&req.ID, &req.CreatorUserID, &req.RequesterPhone, &req.IsProxyRequest, &req.PatientName,
		&req.HospitalAttendantPhone, &req.HospitalName, &req.BloodGroup, &req.BagsNeeded,
		&req.RequisitionProofURL, &req.Lat, &req.Lng,
		&req.Status, &req.MatchedDonorID, &req.Source, &req.CreatedAt, &req.UpdatedAt,
	); err != nil {
		return nil, err
	}
	setRequestExpiry(&req)
	return &req, nil
}

type CreateRequestParams struct {
	CreatorUserID          *string
	RequesterPhone         string
	IsProxyRequest         bool
	PatientName            *string
	HospitalAttendantPhone *string
	HospitalName           string
	BloodGroup             string
	BagsNeeded             int
	RequisitionProofURL    *string
	Lat, Lng               float64
	Source                 string
	FacilityID             *string
	LocationSource         string
	LocationPrecision      string
	LocationLabel          string
	UnlistedFacility       *UnlistedFacilityCandidate
}

type UnlistedFacilityCandidate struct {
	DisplayName, Address, Division, District, Upazila, Thana string
	Provider, ProviderReference                              string
}

func (s *Store) CreateBloodRequest(ctx context.Context, p CreateRequestParams) (*models.BloodRequest, error) {
	if p.BagsNeeded < 1 {
		p.BagsNeeded = 1
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	if p.CreatorUserID != nil {
		// Serialise creation per requester so submissions from multiple devices
		// cannot both pass the active-request count.
		var lockedID string
		if err := tx.QueryRow(ctx, `SELECT id FROM donors WHERE id = $1 FOR UPDATE`, *p.CreatorUserID).Scan(&lockedID); err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				return nil, ErrNotFound
			}
			return nil, err
		}

		var activeCount int
		if err := tx.QueryRow(ctx, `
			SELECT count(*) FROM blood_requests
			WHERE creator_user_id = $1
			  AND ((status = 'PENDING' AND updated_at > now() - INTERVAL '2 hours')
			    OR (status = 'MATCHED' AND updated_at > now() - INTERVAL '12 hours'))
		`, *p.CreatorUserID).Scan(&activeCount); err != nil {
			return nil, err
		}
		if activeCount >= 2 {
			return nil, ErrActiveRequestLimit
		}
	}

	row := tx.QueryRow(ctx, `
		INSERT INTO blood_requests (
			creator_user_id, requester_phone, is_proxy_request, patient_name,
			hospital_attendant_phone, hospital_name, blood_group, bags_needed,
			requisition_proof_url, location, source
		) VALUES (
			$1, $2, $3, $4, $5, $6, $7, $8, $9,
			ST_SetSRID(ST_MakePoint($10, $11), 4326)::geography, $12
		)
		RETURNING `+requestColumns,
		p.CreatorUserID, p.RequesterPhone, p.IsProxyRequest, p.PatientName,
		p.HospitalAttendantPhone, p.HospitalName, p.BloodGroup, p.BagsNeeded,
		p.RequisitionProofURL, p.Lng, p.Lat, p.Source,
	)
	req, err := scanRequest(row)
	if err != nil {
		return nil, err
	}
	locationSource := p.LocationSource
	if locationSource == "" {
		locationSource = "manual_map_pin"
	}
	precision := p.LocationPrecision
	if precision == "" {
		precision = "approximate"
	}
	var candidateID *string
	if p.UnlistedFacility != nil {
		candidate := p.UnlistedFacility
		normalizedName := strings.ToLower(strings.Join(strings.Fields(candidate.DisplayName), " "))
		lockKey := normalizedName
		if strings.TrimSpace(candidate.ProviderReference) != "" {
			lockKey = candidate.Provider + "u0000" + candidate.ProviderReference
		}
		// Serialize submissions for the same provider reference or normalized name so simultaneous
		// requests cannot create duplicate review candidates.
		if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(hashtext($1))`, lockKey); err != nil {
			return nil, err
		}

		var id string
		var confirmations int
		err = tx.QueryRow(ctx, `
			SELECT id, confirmation_count
			FROM unlisted_facility_candidates
			WHERE status = 'pending_review'
			  AND (
			    (NULLIF($1, '') IS NOT NULL AND provider = $2 AND provider_reference = $1)
			    OR (
			      normalized_name = lower(regexp_replace(btrim($3), '[^[:alnum:]]+', ' ', 'g'))
			      AND ST_DWithin(location, ST_SetSRID(ST_MakePoint($4, $5), 4326)::geography, 200)
			    )
			  )
			ORDER BY CASE WHEN provider_reference = $1 AND provider = $2 THEN 0 ELSE 1 END,
			         ST_Distance(location, ST_SetSRID(ST_MakePoint($4, $5), 4326)::geography)
			LIMIT 1 FOR UPDATE`,
			candidate.ProviderReference, candidate.Provider, candidate.DisplayName, p.Lng, p.Lat,
		).Scan(&id, &confirmations)
		if err != nil && !errors.Is(err, pgx.ErrNoRows) {
			return nil, err
		}

		if errors.Is(err, pgx.ErrNoRows) {
			err = tx.QueryRow(ctx, `
				INSERT INTO unlisted_facility_candidates (
					submitted_by_user_id, display_name, normalized_name, address,
					division, district, upazila, thana, location, location_source,
					provider, provider_reference, source_counts
				) VALUES (
					$1, $2, lower(regexp_replace(btrim($2), '[^[:alnum:]]+', ' ', 'g')), $3,
					$4, $5, $6, $7, ST_SetSRID(ST_MakePoint($8, $9), 4326)::geography,
					$10, $11, $12, jsonb_build_object($10, 1)
				) RETURNING id`,
				p.CreatorUserID, candidate.DisplayName, candidate.Address, candidate.Division,
				candidate.District, candidate.Upazila, candidate.Thana, p.Lng, p.Lat,
				locationSource, candidate.Provider, candidate.ProviderReference,
			).Scan(&id)
		} else {
			_, err = tx.Exec(ctx, `
				UPDATE unlisted_facility_candidates
				SET confirmation_count = confirmation_count + 1,
				    source_counts = source_counts || jsonb_build_object(
				        $2, COALESCE((source_counts ->> $2)::integer, 0) + 1),
				    location = ST_SetSRID(ST_MakePoint(
				        (ST_X(location::geometry) * $3 + $4) / ($3 + 1),
				        (ST_Y(location::geometry) * $3 + $5) / ($3 + 1)
				    ), 4326)::geography,
				    address = CASE WHEN btrim(address) = '' THEN $6 ELSE address END,
				    division = CASE WHEN btrim(division) = '' THEN $7 ELSE division END,
				    district = CASE WHEN btrim(district) = '' THEN $8 ELSE district END,
				    upazila = CASE WHEN btrim(upazila) = '' THEN $9 ELSE upazila END,
				    thana = CASE WHEN btrim(thana) = '' THEN $10 ELSE thana END,
				    updated_at = now()
				WHERE id = $1`,
				id, locationSource, confirmations, p.Lng, p.Lat, candidate.Address,
				candidate.Division, candidate.District, candidate.Upazila, candidate.Thana)
		}
		if err != nil {
			return nil, err
		}
		candidateID = &id
	}
	_, err = tx.Exec(ctx, `INSERT INTO request_location_metadata(request_id,facility_id,unlisted_candidate_id,location_source,location_precision,location_label) VALUES($1,$2,$3,$4,$5,$6)`, req.ID, p.FacilityID, candidateID, locationSource, precision, p.LocationLabel)
	if err != nil {
		return nil, err
	}
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return req, nil
}

func (s *Store) GetRequestByID(ctx context.Context, id string) (*models.BloodRequest, error) {
	row := s.pool.QueryRow(ctx, `SELECT `+requestColumns+` FROM blood_requests WHERE id = $1`, id)
	req, err := scanRequest(row)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	return req, err
}

// DeletePendingRequest permanently removes a creator-owned request that is
// still broadcasting. Dependent call-session rows are removed first because
// their foreign key intentionally does not cascade.
func (s *Store) DeletePendingRequest(ctx context.Context, requestID, creatorID string) (*string, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	var ownerID *string
	var status string
	var documentRef *string
	err = tx.QueryRow(ctx, `
		SELECT creator_user_id, status, requisition_proof_url
		FROM blood_requests WHERE id = $1 FOR UPDATE
	`, requestID).Scan(&ownerID, &status, &documentRef)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	if ownerID == nil || *ownerID != creatorID {
		return nil, ErrNotEligible
	}
	if status != models.RequestStatusPending {
		return nil, ErrConflict
	}
	if _, err := tx.Exec(ctx, `DELETE FROM proxy_sessions WHERE request_id = $1`, requestID); err != nil {
		return nil, err
	}
	tag, err := tx.Exec(ctx, `DELETE FROM blood_requests WHERE id = $1 AND status = 'PENDING'`, requestID)
	if err != nil {
		return nil, err
	}
	if tag.RowsAffected() == 0 {
		return nil, ErrConflict
	}
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return documentRef, nil
}

// ListNearbyRequestsForDonor is the donor-facing feed: pending requests of
// the donor's blood group within radiusKM, distance-sorted, excluding any
// request the donor created themselves (self-matching lockout).
func (s *Store) ListNearbyRequestsForDonor(ctx context.Context, donorID, donorPhone string, lat, lng, radiusKM float64, bloodGroup string) ([]models.BloodRequest, error) {
	radiusMeters := radiusKM * 1000

	rows, err := s.pool.Query(ctx, `
		SELECT `+requestColumns+`,
			ST_Distance(location, ST_SetSRID(ST_MakePoint($1, $2), 4326)::geography) AS distance_m
		FROM blood_requests
		WHERE status = 'PENDING'
		  AND updated_at > now() - INTERVAL '2 hours'
		  AND blood_group = $3
		  AND ST_DWithin(location, ST_SetSRID(ST_MakePoint($1, $2), 4326)::geography, $4)
		  AND (creator_user_id IS NULL OR creator_user_id <> $5)
		  AND requester_phone <> $6
		  AND (hospital_attendant_phone IS NULL OR hospital_attendant_phone <> $6)
		ORDER BY distance_m ASC
		LIMIT 50
	`, lng, lat, bloodGroup, radiusMeters, donorID, donorPhone)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var out []models.BloodRequest
	for rows.Next() {
		req, err := scanRequestWithDistance(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, *req)
	}
	return out, rows.Err()
}

func scanRequestWithDistance(r rowScanner) (*models.BloodRequest, error) {
	var req models.BloodRequest
	var distance float64
	if err := r.Scan(
		&req.ID, &req.CreatorUserID, &req.RequesterPhone, &req.IsProxyRequest, &req.PatientName,
		&req.HospitalAttendantPhone, &req.HospitalName, &req.BloodGroup, &req.BagsNeeded,
		&req.RequisitionProofURL, &req.Lat, &req.Lng,
		&req.Status, &req.MatchedDonorID, &req.Source, &req.CreatedAt, &req.UpdatedAt,
		&distance,
	); err != nil {
		return nil, err
	}
	req.DistanceMeters = &distance
	setRequestExpiry(&req)
	return &req, nil
}

// ListNearbyDonorsForRequest finds eligible donors to push-notify right
// after a request is created: matching blood group and available, excluding
// the requester/creator themselves. Cooldown filtering is temporarily disabled
// for end-to-end testing.
func (s *Store) ListNearbyDonorsForRequest(ctx context.Context, req *models.BloodRequest, radiusKM float64) ([]models.Donor, error) {
	radiusMeters := radiusKM * 1000

	rows, err := s.pool.Query(ctx, `
		SELECT `+donorColumns+`
		FROM donors
		WHERE is_available = TRUE
		  AND blood_group = $1
		  AND fcm_token IS NOT NULL AND fcm_token <> ''
		  AND phone_number <> $2
		  AND ($3::uuid IS NULL OR id <> $3)
		  AND ST_DWithin(location, ST_SetSRID(ST_MakePoint($4, $5), 4326)::geography, $6)
		LIMIT 500
	`, req.BloodGroup, req.RequesterPhone, req.CreatorUserID, req.Lng, req.Lat, radiusMeters)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var out []models.Donor
	for rows.Next() {
		d, err := scanDonor(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, *d)
	}
	return out, rows.Err()
}

// AcceptRequest atomically matches a donor to a request. It relies on the
// `WHERE status = 'PENDING'` guard in the UPDATE to resolve the race where
// two donors tap "I Can Donate" at the same moment -- whoever's UPDATE
// commits first wins; the second gets ErrConflict.
func (s *Store) AcceptRequest(ctx context.Context, requestID, donorID string) (*models.BloodRequest, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	req, err := scanRequest(tx.QueryRow(ctx, `SELECT `+requestColumns+` FROM blood_requests WHERE id = $1 FOR UPDATE`, requestID))
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}

	donor, err := scanDonor(tx.QueryRow(ctx, `SELECT `+donorColumns+` FROM donors WHERE id = $1`, donorID))
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}

	if !donor.IsAvailable || donor.BloodGroup != req.BloodGroup || donor.CooldownDaysRemaining() > 0 {
		return nil, ErrNotEligible
	}
	if req.CreatorUserID != nil && *req.CreatorUserID == donorID {
		return nil, ErrSelfMatch
	}
	if donor.PhoneNumber == req.RequesterPhone {
		return nil, ErrSelfMatch
	}
	if req.HospitalAttendantPhone != nil && donor.PhoneNumber == *req.HospitalAttendantPhone {
		return nil, ErrSelfMatch
	}
	if time.Now().UTC().After(req.ExpiresAt) {
		return nil, ErrExpired
	}
	if req.Status != models.RequestStatusPending {
		return nil, ErrConflict
	}

	tag, err := tx.Exec(ctx, `
		UPDATE blood_requests
		SET status = 'MATCHED', matched_donor_id = $1,
			donor_agreed_at = NULL, donor_completed_at = NULL,
			receiver_completed_at = NULL, updated_at = now(), state_revision = state_revision + 1
		WHERE id = $2 AND status = 'PENDING'
		  AND updated_at > now() - INTERVAL '2 hours'
	`, donorID, requestID)
	if err != nil {
		return nil, err
	}
	if tag.RowsAffected() == 0 {
		// Someone else matched it between our SELECT ... FOR UPDATE and here.
		return nil, ErrConflict
	}

	updated, err := scanRequest(tx.QueryRow(ctx, `SELECT `+requestColumns+` FROM blood_requests WHERE id = $1`, requestID))
	if err != nil {
		return nil, err
	}

	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return updated, nil
}

// ReopenRequest releases an unsuccessful conversation so other donors can
// respond again. Only the matched donor or the request creator may release it.
// Reopening starts a fresh two-hour broadcast window via updated_at.
func (s *Store) ReopenRequest(ctx context.Context, requestID, donorID string) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE blood_requests
		SET status = 'PENDING', matched_donor_id = NULL,
			donor_agreed_at = NULL, donor_completed_at = NULL,
			receiver_completed_at = NULL, updated_at = now(), state_revision = state_revision + 1
		WHERE id = $1
		  AND status = 'MATCHED'
		  AND updated_at > now() - INTERVAL '12 hours'
		  AND (matched_donor_id = $2 OR creator_user_id = $2)
	`, requestID, donorID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return ErrNotEligible
	}
	return nil
}

type MatchState struct {
	Status                    string
	Role                      string
	DonorAgreed               bool
	DonorCompleted            bool
	ReceiverCompleted         bool
	Finalized                 bool
	DonorStatusMessage        string
	DonorStatusEtaMinutes     int
	FeedbackSubmitted         bool
	PeerCompletedInteractions int
	PeerRatingsReceived       int
	PeerPositiveRatings       int
	PeerTrustLabel            string
	Revision                  int64
}

// donorStatusMessages are the only values a donor may send -- entirely at
// their discretion, never computed/inferred by the server.
var donorStatusMessages = map[string]bool{
	"NEARBY":     true,
	"ON_THE_WAY": true,
	"STILL_FAR":  true,
}

func matchRole(actorID string, creatorID, matchedID *string) (string, error) {
	if matchedID != nil && actorID == *matchedID {
		return "donor", nil
	}
	if creatorID != nil && actorID == *creatorID {
		return "receiver", nil
	}
	return "", ErrNotEligible
}

func (s *Store) MatchState(ctx context.Context, requestID, actorID string) (*MatchState, error) {
	var creatorID, matchedID *string
	var status string
	var agreedAt, donorDoneAt, receiverDoneAt *time.Time
	var donorStatusMessage *string
	var donorStatusEtaMinutes *int
	var revision int64
	err := s.pool.QueryRow(ctx, `
		SELECT creator_user_id, matched_donor_id, status,
			donor_agreed_at, donor_completed_at, receiver_completed_at,
			donor_status_message, donor_status_eta_minutes, state_revision
		FROM blood_requests WHERE id = $1
	`, requestID).Scan(
		&creatorID, &matchedID, &status, &agreedAt, &donorDoneAt, &receiverDoneAt,
		&donorStatusMessage, &donorStatusEtaMinutes, &revision,
	)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	role, err := matchRole(actorID, creatorID, matchedID)
	if err != nil {
		return nil, err
	}
	message := ""
	if donorStatusMessage != nil {
		message = *donorStatusMessage
	}
	eta := 0
	if donorStatusEtaMinutes != nil {
		eta = *donorStatusEtaMinutes
	}
	state := &MatchState{
		Status: status, Role: role, DonorAgreed: agreedAt != nil,
		DonorCompleted: donorDoneAt != nil, ReceiverCompleted: receiverDoneAt != nil,
		Finalized:             status == models.RequestStatusCompleted,
		DonorStatusMessage:    message,
		DonorStatusEtaMinutes: eta,
		Revision:              revision,
	}
	peerID := creatorID
	if role == "receiver" {
		peerID = matchedID
	}
	if err := s.loadFeedbackState(ctx, state, requestID, actorID, peerID); err != nil {
		return nil, err
	}
	return state, nil
}

// SetDonorStatus records a donor-initiated, free-text-free status update
// ("Nearby" / "On the way" / "Still far" + an optional ETA in minutes) once
// both sides are connected for donation. Purely at the donor's discretion --
// nothing here is ever set automatically, and it only applies while the
// donor has already agreed to proceed and the request is still active.
func (s *Store) SetDonorStatus(ctx context.Context, requestID, donorID, message string, etaMinutes int) (*MatchState, error) {
	if !donorStatusMessages[message] {
		return nil, ErrNotEligible
	}
	tag, err := s.pool.Exec(ctx, `
		UPDATE blood_requests
		SET donor_status_message = $3, donor_status_eta_minutes = $4,
			donor_status_updated_at = now(), updated_at = now(), state_revision = state_revision + 1
		WHERE id = $1 AND matched_donor_id = $2 AND status = 'MATCHED' AND donor_agreed_at IS NOT NULL
	`, requestID, donorID, message, etaMinutes)
	if err != nil {
		return nil, err
	}
	if tag.RowsAffected() == 0 {
		return nil, ErrNotEligible
	}
	return s.MatchState(ctx, requestID, donorID)
}

func (s *Store) AgreeToDonate(ctx context.Context, requestID, donorID string) (*MatchState, error) {
	tag, err := s.pool.Exec(ctx, `
		UPDATE blood_requests
		SET donor_agreed_at = COALESCE(donor_agreed_at, now()), updated_at = now(), state_revision = state_revision + 1
		WHERE id = $1 AND matched_donor_id = $2 AND status = 'MATCHED'
	`, requestID, donorID)
	if err != nil {
		return nil, err
	}
	if tag.RowsAffected() == 0 {
		return nil, ErrNotEligible
	}
	return s.MatchState(ctx, requestID, donorID)
}

// ConfirmComplete records one participant's acknowledgement. Only the second
// acknowledgement finalizes the request and advances the donor's cooldown.
func (s *Store) ConfirmComplete(ctx context.Context, requestID, actorID string) (*MatchState, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	var creatorID, matchedID *string
	var status string
	var agreedAt, donorDoneAt, receiverDoneAt *time.Time
	var donorStatusMessagePtr *string
	var donorStatusEtaPtr *int
	var revision int64
	err = tx.QueryRow(ctx, `
		SELECT creator_user_id, matched_donor_id, status,
			donor_agreed_at, donor_completed_at, receiver_completed_at,
			donor_status_message, donor_status_eta_minutes, state_revision
		FROM blood_requests WHERE id = $1 FOR UPDATE
	`, requestID).Scan(
		&creatorID, &matchedID, &status, &agreedAt, &donorDoneAt, &receiverDoneAt,
		&donorStatusMessagePtr, &donorStatusEtaPtr, &revision,
	)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	role, err := matchRole(actorID, creatorID, matchedID)
	if err != nil || agreedAt == nil ||
		(status != models.RequestStatusMatched && status != models.RequestStatusCompleted) {
		return nil, ErrNotEligible
	}
	donorStatusMessage := ""
	if donorStatusMessagePtr != nil {
		donorStatusMessage = *donorStatusMessagePtr
	}
	donorStatusEta := 0
	if donorStatusEtaPtr != nil {
		donorStatusEta = *donorStatusEtaPtr
	}

	if status == models.RequestStatusCompleted {
		return &MatchState{
			Status: status, Role: role, DonorAgreed: true,
			DonorCompleted: donorDoneAt != nil, ReceiverCompleted: receiverDoneAt != nil,
			Finalized:             true,
			DonorStatusMessage:    donorStatusMessage,
			DonorStatusEtaMinutes: donorStatusEta,
			Revision:              revision,
		}, nil
	}

	column := "receiver_completed_at"
	if role == "donor" {
		column = "donor_completed_at"
	}
	if _, err := tx.Exec(ctx, "UPDATE blood_requests SET "+column+" = COALESCE("+column+", now()), updated_at = now(), state_revision = state_revision + 1 WHERE id = $1", requestID); err != nil {
		return nil, err
	}
	now := time.Now()
	if role == "donor" {
		donorDoneAt = &now
	} else {
		receiverDoneAt = &now
	}
	finalized := donorDoneAt != nil && receiverDoneAt != nil

	if finalized {
		if _, err := tx.Exec(ctx, "UPDATE blood_requests SET status = 'COMPLETED', updated_at = now() WHERE id = $1 AND status = 'MATCHED'", requestID); err != nil {
			return nil, err
		}
		if _, err := tx.Exec(ctx, "UPDATE donors SET last_donated_at = now(), donation_count = donation_count + 1, updated_at = now() WHERE id = $1", *matchedID); err != nil {
			return nil, err
		}
		status = models.RequestStatusCompleted
	}

	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return s.MatchState(ctx, requestID, actorID)
}

// RequestStateRevision returns the current monotonic synchronization version.
func (s *Store) RequestStateRevision(ctx context.Context, requestID string) (int64, error) {
	var revision int64
	err := s.pool.QueryRow(ctx, `SELECT state_revision FROM blood_requests WHERE id = $1`, requestID).Scan(&revision)
	if errors.Is(err, pgx.ErrNoRows) {
		return 0, ErrNotFound
	}
	return revision, err
}

// VoicePeer authorizes calls only between the two app users in an active match.
func (s *Store) VoicePeer(ctx context.Context, requestID, donorID string) (string, error) {
	var creatorID, matchedID *string
	var status string
	err := s.pool.QueryRow(ctx, `
		SELECT creator_user_id, matched_donor_id, status
		FROM blood_requests WHERE id = $1
	`, requestID).Scan(&creatorID, &matchedID, &status)
	if errors.Is(err, pgx.ErrNoRows) {
		return "", ErrNotFound
	}
	if err != nil {
		return "", err
	}
	if status != models.RequestStatusMatched || creatorID == nil || matchedID == nil {
		return "", ErrNotEligible
	}
	if donorID == *creatorID {
		return *matchedID, nil
	}
	if donorID == *matchedID {
		return *creatorID, nil
	}
	return "", ErrNotEligible
}

func (s *Store) VoiceRole(ctx context.Context, requestID, donorID string) (string, error) {
	var matchedID *string
	var status string
	err := s.pool.QueryRow(ctx, `SELECT matched_donor_id, status FROM blood_requests WHERE id = $1`, requestID).Scan(&matchedID, &status)
	if err != nil {
		return "", err
	}
	if status != models.RequestStatusMatched || matchedID == nil {
		return "", ErrNotEligible
	}
	if donorID == *matchedID {
		return "donor", nil
	}
	return "requester", nil
}
func (s *Store) DonorIDFromVoiceIdentity(ctx context.Context, identity string) (string, error) {
	const prefix = "donor_"
	if !strings.HasPrefix(identity, prefix) {
		return "", ErrNotEligible
	}
	compact := strings.TrimPrefix(identity, prefix)
	if len(compact) != 32 {
		return "", ErrNotEligible
	}
	id := compact[0:8] + "-" + compact[8:12] + "-" + compact[12:16] + "-" + compact[16:20] + "-" + compact[20:32]
	var found string
	err := s.pool.QueryRow(ctx, `SELECT id FROM donors WHERE id = $1`, id).Scan(&found)
	if errors.Is(err, pgx.ErrNoRows) {
		return "", ErrNotFound
	}
	return found, err
}

func (s *Store) ListRequestsByCreator(ctx context.Context, donorID string) ([]models.BloodRequest, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+requestColumns+`
		FROM blood_requests
		WHERE creator_user_id = $1
		ORDER BY created_at DESC
		LIMIT 100
	`, donorID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var out []models.BloodRequest
	for rows.Next() {
		req, err := scanRequest(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, *req)
	}
	return out, rows.Err()
}

// --- Proxy (masked calling) sessions ---

type ProxySession struct {
	ID               string
	RequestID        string
	DonorID          string
	TwilioSessionSID string
	Status           string
}

func (s *Store) CreateProxySession(ctx context.Context, requestID, donorID, twilioSID string) (*ProxySession, error) {
	var ps ProxySession
	err := s.pool.QueryRow(ctx, `
		INSERT INTO proxy_sessions (request_id, donor_id, twilio_proxy_session_sid)
		VALUES ($1, $2, $3)
		RETURNING id, request_id, donor_id, twilio_proxy_session_sid, status
	`, requestID, donorID, twilioSID).Scan(&ps.ID, &ps.RequestID, &ps.DonorID, &ps.TwilioSessionSID, &ps.Status)
	if err != nil {
		return nil, err
	}
	return &ps, nil
}

func (s *Store) GetActiveProxySessionByRequest(ctx context.Context, requestID string) (*ProxySession, error) {
	var ps ProxySession
	err := s.pool.QueryRow(ctx, `
		SELECT id, request_id, donor_id, twilio_proxy_session_sid, status
		FROM proxy_sessions
		WHERE request_id = $1 AND status = 'ACTIVE'
		ORDER BY created_at DESC
		LIMIT 1
	`, requestID).Scan(&ps.ID, &ps.RequestID, &ps.DonorID, &ps.TwilioSessionSID, &ps.Status)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	return &ps, nil
}

func (s *Store) CloseProxySession(ctx context.Context, id string) error {
	_, err := s.pool.Exec(ctx, `
		UPDATE proxy_sessions SET status = 'CLOSED', closed_at = now() WHERE id = $1
	`, id)
	return err
}

// ExpiryResult contains the external resources and devices affected by one
// expiry sweep.
type ExpiryResult struct {
	SessionSIDs []string
	FCMTokens   []string
}

// ExpireStaleRequests ends stale broadcasts after two hours and stale connected matches after twelve hours.
func (s *Store) ExpireStaleRequests(ctx context.Context) (*ExpiryResult, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	rows, err := tx.Query(ctx, `
		UPDATE blood_requests
		SET status = 'EXPIRED', updated_at = now()
		WHERE (status = 'PENDING' AND updated_at <= now() - INTERVAL '2 hours')
		   OR (status = 'MATCHED' AND updated_at <= now() - INTERVAL '12 hours')
		RETURNING id
	`)
	if err != nil {
		return nil, err
	}
	var requestIDs []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return nil, err
		}
		requestIDs = append(requestIDs, id)
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return nil, err
	}
	rows.Close()
	result := &ExpiryResult{}
	if len(requestIDs) == 0 {
		if err := tx.Commit(ctx); err != nil {
			return nil, err
		}
		return result, nil
	}

	sessionRows, err := tx.Query(ctx, `
		UPDATE proxy_sessions
		SET status = 'CLOSED', closed_at = now()
		WHERE status = 'ACTIVE' AND request_id = ANY($1::uuid[])
		RETURNING twilio_proxy_session_sid
	`, requestIDs)
	if err != nil {
		return nil, err
	}
	for sessionRows.Next() {
		var sid string
		if err := sessionRows.Scan(&sid); err != nil {
			sessionRows.Close()
			return nil, err
		}
		if sid != "" {
			result.SessionSIDs = append(result.SessionSIDs, sid)
		}
	}
	if err := sessionRows.Err(); err != nil {
		sessionRows.Close()
		return nil, err
	}
	sessionRows.Close()

	tokenRows, err := tx.Query(ctx, `
		SELECT DISTINCT d.fcm_token
		FROM donors d
		JOIN blood_requests r
		  ON d.id = r.creator_user_id OR d.id = r.matched_donor_id
		WHERE r.id = ANY($1::uuid[])
		  AND d.fcm_token IS NOT NULL AND d.fcm_token <> ''
	`, requestIDs)
	if err != nil {
		return nil, err
	}
	for tokenRows.Next() {
		var token string
		if err := tokenRows.Scan(&token); err != nil {
			tokenRows.Close()
			return nil, err
		}
		result.FCMTokens = append(result.FCMTokens, token)
	}
	if err := tokenRows.Err(); err != nil {
		tokenRows.Close()
		return nil, err
	}
	tokenRows.Close()
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return result, nil
}

// DeleteAccountData removes data owned by a donor while preserving requests
// owned by other users. For those requests, only the departing donor's match
// association is removed; an active match is returned to broadcast mode.
func (s *Store) DeleteAccountData(ctx context.Context, donorID string) ([]string, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback(ctx)

	rows, err := tx.Query(ctx, `
		SELECT DISTINCT ps.twilio_proxy_session_sid
		FROM proxy_sessions ps
		JOIN blood_requests br ON br.id = ps.request_id
		WHERE ps.donor_id = $1 OR br.creator_user_id = $1 OR br.matched_donor_id = $1
	`, donorID)
	if err != nil {
		return nil, err
	}
	var sessionSIDs []string
	for rows.Next() {
		var sid string
		if err := rows.Scan(&sid); err != nil {
			rows.Close()
			return nil, err
		}
		if sid != "" {
			sessionSIDs = append(sessionSIDs, sid)
		}
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return nil, err
	}
	rows.Close()

	if _, err := tx.Exec(ctx, `
		DELETE FROM proxy_sessions
		WHERE donor_id = $1 OR request_id IN (
			SELECT id FROM blood_requests WHERE creator_user_id = $1 OR matched_donor_id = $1
		)
	`, donorID); err != nil {
		return nil, err
	}
	if _, err := tx.Exec(ctx, `DELETE FROM blood_requests WHERE creator_user_id = $1`, donorID); err != nil {
		return nil, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE blood_requests
		SET matched_donor_id = NULL,
			status = CASE WHEN status = 'MATCHED' THEN 'PENDING' ELSE status END,
			donor_agreed_at = NULL,
			donor_completed_at = NULL,
			receiver_completed_at = NULL,
			updated_at = now()
		WHERE matched_donor_id = $1
	`, donorID); err != nil {
		return nil, err
	}
	if _, err := tx.Exec(ctx, `DELETE FROM donors WHERE id = $1`, donorID); err != nil {
		return nil, err
	}
	if err := tx.Commit(ctx); err != nil {
		return nil, err
	}
	return sessionSIDs, nil
}
