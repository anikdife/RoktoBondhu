package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"strings"

	"rokto-bondhu-backend/internal/store"
)

const adminCandidateBatchSize = 50

type adminCandidateReviewPayload struct {
	Action          string  `json:"action"`
	FacilityID      string  `json:"facility_id"`
	DisplayName     string  `json:"display_name"`
	Address         string  `json:"address"`
	Division        string  `json:"division"`
	District        string  `json:"district"`
	Upazila         string  `json:"upazila"`
	Thana           string  `json:"thana"`
	Latitude        float64 `json:"latitude"`
	Longitude       float64 `json:"longitude"`
	RejectionReason string  `json:"rejection_reason"`
}

func (s *Server) handleAdminUnlistedFacilityCandidates(w http.ResponseWriter, r *http.Request) {
	status := strings.TrimSpace(r.URL.Query().Get("status"))
	if status == "" {
		status = "pending_review"
	}
	allowed := map[string]bool{
		"pending_review": true, "approved_new": true,
		"matched_existing": true, "rejected": true,
	}
	if !allowed[status] {
		respondError(w, http.StatusBadRequest, "invalid candidate status")
		return
	}
	items, err := s.store.ListUnlistedFacilityCandidates(r.Context(), status, adminCandidateBatchSize)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "loading unlisted facility candidates")
		return
	}
	respondJSON(w, http.StatusOK, items)
}

func (s *Server) handleAdminFacilitySearch(w http.ResponseWriter, r *http.Request) {
	query := strings.TrimSpace(r.URL.Query().Get("q"))
	if len(query) < 2 {
		respondError(w, http.StatusBadRequest, "search query must contain at least 2 characters")
		return
	}
	items, err := s.store.SearchFacilities(r.Context(), query, 12)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "searching canonical facilities")
		return
	}
	respondJSON(w, http.StatusOK, items)
}

func (s *Server) handleAdminReviewUnlistedFacilityCandidate(w http.ResponseWriter, r *http.Request) {
	candidateID := strings.TrimSpace(r.PathValue("id"))
	if candidateID == "" {
		respondError(w, http.StatusBadRequest, "candidate id is required")
		return
	}
	r.Body = http.MaxBytesReader(w, r.Body, 64<<10)
	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()
	var payload adminCandidateReviewPayload
	if err := decoder.Decode(&payload); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON: "+err.Error())
		return
	}
	payload.Action = strings.TrimSpace(payload.Action)
	payload.FacilityID = strings.TrimSpace(payload.FacilityID)
	payload.DisplayName = strings.TrimSpace(payload.DisplayName)
	payload.RejectionReason = strings.TrimSpace(payload.RejectionReason)
	if payload.Action != "approve_new" && payload.Action != "match_existing" && payload.Action != "reject" {
		respondError(w, http.StatusBadRequest, "action must be approve_new, match_existing, or reject")
		return
	}
	if payload.Action == "match_existing" && payload.FacilityID == "" {
		respondError(w, http.StatusBadRequest, "facility_id is required when matching an existing facility")
		return
	}
	if payload.Action == "reject" && payload.RejectionReason == "" {
		respondError(w, http.StatusBadRequest, "rejection_reason is required when rejecting a candidate")
		return
	}
	if payload.Action != "reject" && payload.DisplayName == "" {
		respondError(w, http.StatusBadRequest, "display_name is required")
		return
	}
	fields := map[string]string{
		"display_name": payload.DisplayName, "address": payload.Address,
		"division": payload.Division, "district": payload.District,
		"upazila": payload.Upazila, "thana": payload.Thana,
		"rejection_reason": payload.RejectionReason,
	}
	for name, value := range fields {
		if len(strings.TrimSpace(value)) > 500 {
			respondError(w, http.StatusBadRequest, fmt.Sprintf("%s is too long", name))
			return
		}
	}
	if payload.Latitude < -90 || payload.Latitude > 90 || payload.Longitude < -180 || payload.Longitude > 180 {
		respondError(w, http.StatusBadRequest, "candidate coordinates are outside valid latitude/longitude ranges")
		return
	}
	username, _, _ := r.BasicAuth()
	result, err := s.store.ReviewUnlistedFacilityCandidate(r.Context(), candidateID, store.AdminFacilityCandidateReview{
		Action: payload.Action, FacilityID: payload.FacilityID,
		DisplayName: payload.DisplayName, Address: strings.TrimSpace(payload.Address),
		Division: strings.TrimSpace(payload.Division), District: strings.TrimSpace(payload.District),
		Upazila: strings.TrimSpace(payload.Upazila), Thana: strings.TrimSpace(payload.Thana),
		Latitude: payload.Latitude, Longitude: payload.Longitude,
		RejectionReason: payload.RejectionReason, ReviewedBy: username,
	})
	if errors.Is(err, store.ErrNotFound) {
		respondError(w, http.StatusNotFound, "candidate or canonical facility was not found")
		return
	}
	if errors.Is(err, store.ErrCandidateAlreadyReviewed) {
		respondError(w, http.StatusConflict, err.Error())
		return
	}
	if err != nil {
		respondError(w, http.StatusInternalServerError, "reviewing facility candidate")
		return
	}
	respondJSON(w, http.StatusOK, result)
}
