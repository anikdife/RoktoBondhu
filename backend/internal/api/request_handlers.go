package api

import (
	"errors"
	"log"
	"net/http"
	"strconv"

	"rokto-bondhu-backend/internal/models"
	"rokto-bondhu-backend/internal/store"
)

type requestResponse struct {
	ID                     string   `json:"id"`
	IsProxyRequest         bool     `json:"is_proxy_request"`
	PatientName            *string  `json:"patient_name,omitempty"`
	HospitalAttendantPhone *string  `json:"hospital_attendant_phone,omitempty"`
	HospitalName           string   `json:"hospital_name"`
	BloodGroup             string   `json:"blood_group"`
	BagsNeeded             int      `json:"bags_needed"`
	HasRequisitionProof    bool     `json:"has_requisition_proof"`
	Lat                    float64  `json:"lat"`
	Lng                    float64  `json:"lng"`
	Status                 string   `json:"status"`
	Source                 string   `json:"source"`
	DistanceMeters         *float64 `json:"distance_meters,omitempty"`
	CreatedAt              string   `json:"created_at"`
	ExpiresAt              string   `json:"expires_at"`
}

func newRequestResponse(req *models.BloodRequest) requestResponse {
	return requestResponse{
		ID:                     req.ID,
		IsProxyRequest:         req.IsProxyRequest,
		PatientName:            req.PatientName,
		HospitalAttendantPhone: req.HospitalAttendantPhone,
		HospitalName:           req.HospitalName,
		BloodGroup:             req.BloodGroup,
		BagsNeeded:             req.BagsNeeded,
		HasRequisitionProof:    req.RequisitionProofURL != nil && *req.RequisitionProofURL != "",
		Lat:                    req.Lat,
		Lng:                    req.Lng,
		Status:                 req.Status,
		Source:                 req.Source,
		DistanceMeters:         req.DistanceMeters,
		CreatedAt:              req.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		ExpiresAt:              req.ExpiresAt.Format("2006-01-02T15:04:05Z07:00"),
	}
}

type createRequestBody struct {
	ForSelf             bool    `json:"for_self"`
	PatientName         *string `json:"patient_name,omitempty"`
	AttendantPhone      *string `json:"attendant_phone,omitempty"`
	HospitalName        string  `json:"hospital_name"`
	BloodGroup          string  `json:"blood_group"`
	BagsNeeded          int     `json:"bags_needed"`
	RequisitionProofURL *string `json:"requisition_proof_url,omitempty"`
	Lat                 float64 `json:"lat"`
	Lng                 float64 `json:"lng"`
	FacilityID          *string `json:"facility_id,omitempty"`
	LocationSource      string  `json:"location_source"`
	LocationPrecision   string  `json:"location_precision"`
	LocationLabel       string  `json:"location_label"`
	UnlistedAddress     string  `json:"unlisted_address"`
	UnlistedDivision    string  `json:"unlisted_division"`
	UnlistedDistrict    string  `json:"unlisted_district"`
	UnlistedUpazila     string  `json:"unlisted_upazila"`
	UnlistedThana       string  `json:"unlisted_thana"`
	LocationProvider    string  `json:"location_provider"`
	ProviderReference   string  `json:"provider_reference"`
}

// handleCreateRequest is the "3-tap emergency broadcast" endpoint. It
// creates the request row, then immediately fans out push notifications
// to nearby eligible donors -- the whole "radar searching" experience on
// the client is just this endpoint's response plus the subsequent
// GET /requests/{id} polling or a push-triggered refresh.
func (s *Server) handleCreateRequest(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)

	var body createRequestBody
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return
	}
	if body.HospitalName == "" {
		respondError(w, http.StatusBadRequest, "hospital_name is required")
		return
	}
	if !validBloodGroups[body.BloodGroup] {
		respondError(w, http.StatusBadRequest, "blood_group must be one of A+, A-, B+, B-, AB+, AB-, O+, O-")
		return
	}
	if !validLatLng(body.Lat, body.Lng) {
		respondError(w, http.StatusBadRequest, "lat/lng out of range")
		return
	}
	if !body.ForSelf && (body.AttendantPhone == nil || *body.AttendantPhone == "") {
		respondError(w, http.StatusBadRequest, "attendant_phone is required when requesting for someone else")
		return
	}
	if body.BagsNeeded < 1 {
		body.BagsNeeded = 1
	}

	validSources := map[string]bool{"facility_database": true, "osm_user_selected": true, "device_gps_confirmed": true, "manual_map_pin": true, "administrative_area_approximation": true}
	if body.LocationSource == "" {
		body.LocationSource = "manual_map_pin"
	}
	if !validSources[body.LocationSource] {
		respondError(w, http.StatusBadRequest, "invalid location_source")
		return
	}
	if body.LocationPrecision == "" {
		body.LocationPrecision = "approximate"
	}
	if body.LocationPrecision != "exact" && body.LocationPrecision != "nearby" && body.LocationPrecision != "approximate" {
		respondError(w, http.StatusBadRequest, "invalid location_precision")
		return
	}
	creatorID := identity.Donor.ID
	params := store.CreateRequestParams{
		CreatorUserID:          &creatorID,
		RequesterPhone:         identity.Donor.PhoneNumber,
		IsProxyRequest:         !body.ForSelf,
		PatientName:            body.PatientName,
		HospitalAttendantPhone: body.AttendantPhone,
		HospitalName:           body.HospitalName,
		BloodGroup:             body.BloodGroup,
		BagsNeeded:             body.BagsNeeded,
		RequisitionProofURL:    body.RequisitionProofURL,
		Lat:                    body.Lat,
		Lng:                    body.Lng,
		Source:                 models.RequestSourceApp,
		FacilityID:             body.FacilityID,
		LocationSource:         body.LocationSource,
		LocationPrecision:      body.LocationPrecision,
		LocationLabel:          body.LocationLabel,
	}
	if body.FacilityID == nil && (body.LocationSource == "osm_user_selected" || body.LocationProvider == "manual") {
		params.UnlistedFacility = &store.UnlistedFacilityCandidate{DisplayName: body.HospitalName, Address: body.UnlistedAddress, Division: body.UnlistedDivision, District: body.UnlistedDistrict, Upazila: body.UnlistedUpazila, Thana: body.UnlistedThana, Provider: body.LocationProvider, ProviderReference: body.ProviderReference}
	}

	req, err := s.store.CreateBloodRequest(r.Context(), params)
	if err != nil {
		if errors.Is(err, store.ErrActiveRequestLimit) {
			respondError(w, http.StatusConflict, "You already have 2 active requests. Complete or revoke one before creating another.")
		} else {
			respondError(w, http.StatusInternalServerError, "creating request: "+err.Error())
		}
		return
	}

	s.notifyNearbyDonors(r, req)

	respondJSON(w, http.StatusCreated, newRequestResponse(req))
}

// notifyNearbyDonors looks up eligible donors and fans out a push alert.
// It never fails the request creation itself -- a push delivery problem
// shouldn't roll back a life-critical broadcast that's already live and
// visible in the nearby-requests feed.
func (s *Server) notifyNearbyDonors(r *http.Request, req *models.BloodRequest) {
	donors, err := s.store.ListNearbyDonorsForRequest(r.Context(), req, s.cfg.RequestRadiusKM)
	if err != nil {
		log.Printf("finding nearby donors for request %s: %v", req.ID, err)
		return
	}

	tokens := make([]string, 0, len(donors))
	for _, d := range donors {
		if d.FCMToken != "" {
			tokens = append(tokens, d.FCMToken)
		}
	}

	title := req.BloodGroup + " blood needed / à¦°à¦•à§à¦¤ à¦ªà§à¦°à¦¯à¦¼à§‹à¦œà¦¨"
	body := req.HospitalName
	data := map[string]string{
		"type":       "blood_request",
		"request_id": req.ID,
	}
	s.fcm.SendToTokens(r.Context(), tokens, title, body, data)
}

// notifyMatchPeer sends a small revisioned refresh signal after the database
// mutation commits. The receiving app always fetches authoritative state.
func (s *Server) notifyMatchPeer(r *http.Request, requestID, actorID, event, title, body string, revision int64) {
	req, err := s.store.GetRequestByID(r.Context(), requestID)
	if err != nil {
		log.Printf("loading participants for sync event %s: %v", requestID, err)
		return
	}
	var peerID *string
	peerRole := "requester"
	if req.MatchedDonorID != nil && *req.MatchedDonorID == actorID {
		peerID = req.CreatorUserID
	} else {
		peerID = req.MatchedDonorID
		peerRole = "donor"
	}
	if peerID == nil {
		return
	}
	peer, err := s.store.GetDonorByID(r.Context(), *peerID)
	if err != nil || peer.FCMToken == "" {
		return
	}
	s.fcm.SendToTokens(r.Context(), []string{peer.FCMToken}, title, body, map[string]string{
		"type": "match_state_changed", "event": event, "request_id": requestID,
		"recipient_role": peerRole, "revision": strconv.FormatInt(revision, 10),
	})
}
func (s *Server) handleListNearby(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)

	lat, lng, ok := parseLatLngQuery(r)
	if !ok {
		respondError(w, http.StatusBadRequest, "lat and lng query parameters are required")
		return
	}
	radiusKM := s.cfg.RequestRadiusKM
	if v := r.URL.Query().Get("radius_km"); v != "" {
		if parsed, err := strconv.ParseFloat(v, 64); err == nil && parsed > 0 {
			radiusKM = parsed
		}
	}

	requests, err := s.store.ListNearbyRequestsForDonor(r.Context(), identity.Donor.ID, identity.Donor.PhoneNumber, lat, lng, radiusKM, identity.Donor.BloodGroup)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "listing nearby requests: "+err.Error())
		return
	}

	out := make([]requestResponse, 0, len(requests))
	for i := range requests {
		out = append(out, newRequestResponse(&requests[i]))
	}
	respondJSON(w, http.StatusOK, out)
}

func (s *Server) handleListMine(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)

	requests, err := s.store.ListRequestsByCreator(r.Context(), identity.Donor.ID)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "listing your requests: "+err.Error())
		return
	}

	out := make([]requestResponse, 0, len(requests))
	for i := range requests {
		out = append(out, newRequestResponse(&requests[i]))
	}
	respondJSON(w, http.StatusOK, out)
}

// handleDeleteRequest permanently revokes a request that is still being
// broadcast. Only its authenticated creator can perform this action.
func (s *Server) handleDeleteRequest(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	requestID := r.PathValue("id")

	documentRef, err := s.store.DeletePendingRequest(r.Context(), requestID, identity.Donor.ID)
	if err != nil {
		switch {
		case errors.Is(err, store.ErrNotFound):
			respondError(w, http.StatusNotFound, "request not found")
		case errors.Is(err, store.ErrNotEligible):
			respondError(w, http.StatusForbidden, "only the requester can revoke this request")
		case errors.Is(err, store.ErrConflict):
			respondError(w, http.StatusConflict, "this request is no longer being broadcast and cannot be revoked")
		default:
			respondError(w, http.StatusInternalServerError, "revoking request: "+err.Error())
		}
		return
	}
	if documentRef != nil {
		if err := s.removeRequestDocument(*documentRef); err != nil {
			log.Printf("removing proof document for revoked request %s: %v", requestID, err)
			respondError(w, http.StatusInternalServerError, "request revoked but its document could not be removed")
			return
		}
	}
	w.WriteHeader(http.StatusNoContent)
}

// handleAcceptRequest is "I Can Donate" -- it matches the donor to the
// request and opens the masked-calling Proxy session in the same call, so
// the client can go straight from tapping Accept to showing the masked
// call button.
func (s *Server) handleAcceptRequest(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	requestID := r.PathValue("id")

	var body struct {
		EligibilityConfirmed bool `json:"eligibility_confirmed"`
	}
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if !body.EligibilityConfirmed {
		respondError(w, http.StatusUnprocessableEntity, "complete the donor safety check before responding")
		return
	}

	req, err := s.store.AcceptRequest(r.Context(), requestID, identity.Donor.ID)
	if err != nil {
		switch {
		case errors.Is(err, store.ErrNotFound):
			respondError(w, http.StatusNotFound, "request not found")
		case errors.Is(err, store.ErrSelfMatch):
			respondError(w, http.StatusForbidden, "you cannot accept your own blood request")
		case errors.Is(err, store.ErrNotEligible):
			respondError(w, http.StatusUnprocessableEntity, "you are not currently eligible for this blood request")
		case errors.Is(err, store.ErrExpired):
			respondError(w, http.StatusGone, "this unresponded blood request expired after 2 hours")
		case errors.Is(err, store.ErrConflict):
			respondError(w, http.StatusConflict, "this request was already matched by another donor")
		default:
			respondError(w, http.StatusInternalServerError, "accepting request: "+err.Error())
		}
		return
	}

	if state, stateErr := s.store.MatchState(r.Context(), requestID, identity.Donor.ID); stateErr == nil {
		s.notifyMatchPeer(r, requestID, identity.Donor.ID, "accepted", "Donor connected", "A donor accepted your blood request. Open the app to continue.", state.Revision)
	}

	respondJSON(w, http.StatusOK, map[string]any{
		"request": newRequestResponse(req),
		"contact": map[string]string{"request_id": req.ID, "instructions": "Private in-app calling is available while this donation remains matched."},
	})
}

// handleReopenRequest releases a temporary match when the requester and donor
// cannot agree, making the request available to nearby donors again.
func (s *Server) handleReopenRequest(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	requestID := r.PathValue("id")
	// Capture participants before reopening clears matched_donor_id.
	requestBeforeReopen, _ := s.store.GetRequestByID(r.Context(), requestID)

	if err := s.store.ReopenRequest(r.Context(), requestID, identity.Donor.ID); err != nil {
		if errors.Is(err, store.ErrNotEligible) {
			respondError(w, http.StatusConflict, "only the matched donor or requester can reopen an active match")
			return
		}
		respondError(w, http.StatusInternalServerError, "reopening request: "+err.Error())
		return
	}

	revision, _ := s.store.RequestStateRevision(r.Context(), requestID)
	if requestBeforeReopen != nil {
		var peerID *string
		peerRole := "receiver"
		if requestBeforeReopen.MatchedDonorID != nil && *requestBeforeReopen.MatchedDonorID == identity.Donor.ID {
			peerID = requestBeforeReopen.CreatorUserID
		} else {
			peerID = requestBeforeReopen.MatchedDonorID
			peerRole = "donor"
		}
		if peerID != nil {
			if peer, donorErr := s.store.GetDonorByID(r.Context(), *peerID); donorErr == nil && peer.FCMToken != "" {
				s.fcm.SendToTokens(r.Context(), []string{peer.FCMToken}, "Blood request reopened", "This match ended and the request is broadcasting again.", map[string]string{
					"type": "match_state_changed", "event": "reopened", "request_id": requestID, "recipient_role": peerRole, "revision": strconv.FormatInt(revision, 10),
				})
			}
		}
	}
	if session, err := s.store.GetActiveProxySessionByRequest(r.Context(), requestID); err == nil {
		if err := s.twilio.CloseSession(r.Context(), session.TwilioSessionSID); err != nil {
			log.Printf("closing twilio proxy session for reopened request %s: %v", requestID, err)
		}
		_ = s.store.CloseProxySession(r.Context(), session.ID)
	}

	respondJSON(w, http.StatusOK, map[string]string{"status": "pending"})
}
func (s *Server) openMaskedCall(r *http.Request, req *models.BloodRequest, donor *models.Donor) (*models.MatchContact, error) {
	sessionSID, err := s.twilio.CreateSession(r.Context(), "req-"+req.ID)
	if err != nil {
		return nil, err
	}

	if _, err := s.store.CreateProxySession(r.Context(), req.ID, donor.ID, sessionSID); err != nil {
		return nil, err
	}

	requesterPhone := req.RequesterPhone
	if req.HospitalAttendantPhone != nil && *req.HospitalAttendantPhone != "" {
		requesterPhone = *req.HospitalAttendantPhone
	}

	// AddParticipant returns each participant's masked "proxy identifier" --
	// the number OTHER participants dial to reach THAT person. The donor is
	// the one calling here, so what they need back is the REQUESTER's masked
	// number, not their own.
	requesterMaskedNumber, err := s.twilio.AddParticipant(r.Context(), sessionSID, "requester", requesterPhone)
	if err != nil {
		return nil, err
	}
	if _, err := s.twilio.AddParticipant(r.Context(), sessionSID, "donor", donor.PhoneNumber); err != nil {
		return nil, err
	}

	return &models.MatchContact{
		RequestID:         req.ID,
		ProxySessionID:    sessionSID,
		MaskedProxyNumber: requesterMaskedNumber,
		Instructions:      "Your real number stays hidden. Dial this number to reach the requester -- it stops working once you mark the donation complete.",
	}, nil
}

func matchStateResponse(state *store.MatchState) map[string]any {
	return map[string]any{
		"status":                      state.Status,
		"role":                        state.Role,
		"donor_agreed":                state.DonorAgreed,
		"donor_completed":             state.DonorCompleted,
		"receiver_completed":          state.ReceiverCompleted,
		"finalized":                   state.Finalized,
		"donor_status_message":        state.DonorStatusMessage,
		"donor_status_eta_minutes":    state.DonorStatusEtaMinutes,
		"feedback_submitted":          state.FeedbackSubmitted,
		"peer_completed_interactions": state.PeerCompletedInteractions,
		"peer_ratings_received":       state.PeerRatingsReceived,
		"peer_trust_label":            state.PeerTrustLabel,
		"revision":                    state.Revision,
	}
}

func (s *Server) handleMatchState(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	state, err := s.store.MatchState(r.Context(), r.PathValue("id"), identity.Donor.ID)
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			respondError(w, http.StatusNotFound, "request not found")
		} else if errors.Is(err, store.ErrNotEligible) {
			respondError(w, http.StatusForbidden, "you are not a participant in this donation")
		} else {
			respondError(w, http.StatusInternalServerError, "loading match state: "+err.Error())
		}
		return
	}
	respondJSON(w, http.StatusOK, matchStateResponse(state))
}

func (s *Server) handleAgreeToDonate(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	state, err := s.store.AgreeToDonate(r.Context(), r.PathValue("id"), identity.Donor.ID)
	if err != nil {
		if errors.Is(err, store.ErrNotEligible) {
			respondError(w, http.StatusConflict, "only the matched donor can agree to proceed")
		} else {
			respondError(w, http.StatusInternalServerError, "recording agreement: "+err.Error())
		}
		return
	}
	s.notifyMatchPeer(r, r.PathValue("id"), identity.Donor.ID, "donor_agreed", "Donation agreed", "The donor agreed to proceed.", state.Revision)
	respondJSON(w, http.StatusOK, matchStateResponse(state))
}

// handleSetDonorStatus lets the connected donor -- and only the donor --
// share a coarse, self-chosen status ("Nearby" / "On the way" / "Still far")
// plus an optional ETA with the receiver. This is entirely the donor's
// discretion: nothing is inferred, computed, or sent automatically, and no
// coordinates are involved.
func (s *Server) handleSetDonorStatus(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	var body struct {
		Message    string `json:"message"`
		EtaMinutes int    `json:"eta_minutes"`
	}
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	state, err := s.store.SetDonorStatus(r.Context(), r.PathValue("id"), identity.Donor.ID, body.Message, body.EtaMinutes)
	if err != nil {
		if errors.Is(err, store.ErrNotEligible) {
			respondError(w, http.StatusConflict, "only the connected donor can send a status update")
		} else {
			respondError(w, http.StatusInternalServerError, "sending status update: "+err.Error())
		}
		return
	}
	s.notifyMatchPeer(r, r.PathValue("id"), identity.Donor.ID, "journey_updated", "Donor journey updated", "The donor shared a new journey status or ETA.", state.Revision)
	respondJSON(w, http.StatusOK, matchStateResponse(state))
}

// Each participant confirms independently. The second confirmation finalizes
// the request, closes calling, and records exactly one donation for the donor.
func (s *Server) handleCompleteRequest(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	requestID := r.PathValue("id")

	state, err := s.store.ConfirmComplete(r.Context(), requestID, identity.Donor.ID)
	if err != nil {
		if errors.Is(err, store.ErrNotEligible) {
			respondError(w, http.StatusConflict, "agreement is required and only donation participants can confirm completion")
			return
		}
		if errors.Is(err, store.ErrNotFound) {
			respondError(w, http.StatusNotFound, "request not found")
			return
		}
		respondError(w, http.StatusInternalServerError, "confirming completion: "+err.Error())
		return
	}

	s.notifyMatchPeer(r, requestID, identity.Donor.ID, "completion_updated", "Donation status updated", "The other participant updated the donation status.", state.Revision)
	if state.Finalized {
		if session, err := s.store.GetActiveProxySessionByRequest(r.Context(), requestID); err == nil {
			if err := s.twilio.CloseSession(r.Context(), session.TwilioSessionSID); err != nil {
				log.Printf("closing twilio proxy session for request %s: %v", requestID, err)
			}
			_ = s.store.CloseProxySession(r.Context(), session.ID)
		}
	}

	respondJSON(w, http.StatusOK, matchStateResponse(state))
}
func parseLatLngQuery(r *http.Request) (lat, lng float64, ok bool) {
	q := r.URL.Query()
	latStr, lngStr := q.Get("lat"), q.Get("lng")
	if latStr == "" || lngStr == "" {
		return 0, 0, false
	}
	var err error
	lat, err = strconv.ParseFloat(latStr, 64)
	if err != nil {
		return 0, 0, false
	}
	lng, err = strconv.ParseFloat(lngStr, 64)
	if err != nil {
		return 0, 0, false
	}
	if !validLatLng(lat, lng) {
		return 0, 0, false
	}
	return lat, lng, true
}
