package api

import (
	"net/http"

	"rokto-bondhu-backend/internal/models"
	"rokto-bondhu-backend/internal/store"
)

// externalRequestBody matches the JSON your Google Apps Script (bound to
// the pinned Facebook-group form) should POST to this endpoint. See
// roadmap Phase 7 -- this is the "Option B" lightweight ingestion path;
// upgrading to Facebook's native Lead Ads webhook later just means
// swapping what calls this same endpoint.
type externalRequestBody struct {
	PatientName  string  `json:"patient_name"`
	HospitalName string  `json:"hospital_name"`
	BloodGroup   string  `json:"blood_group"`
	ContactPhone string  `json:"contact_phone"`
	BagsNeeded   int     `json:"bags_needed"`
	Lat          *float64 `json:"lat,omitempty"`
	Lng          *float64 `json:"lng,omitempty"`
}

func (s *Server) handleExternalIngest(w http.ResponseWriter, r *http.Request) {
	if s.cfg.ExternalWebhookSecret == "" {
		respondError(w, http.StatusNotImplemented, "external ingestion is not configured (set EXTERNAL_WEBHOOK_SECRET)")
		return
	}
	if r.Header.Get("X-Webhook-Secret") != s.cfg.ExternalWebhookSecret {
		respondError(w, http.StatusUnauthorized, "invalid webhook secret")
		return
	}

	var body externalRequestBody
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
	if body.ContactPhone == "" {
		respondError(w, http.StatusBadRequest, "contact_phone is required")
		return
	}
	if body.BagsNeeded < 1 {
		body.BagsNeeded = 1
	}

	var lat, lng float64
	if body.Lat != nil && body.Lng != nil {
		lat, lng = *body.Lat, *body.Lng
	} else {
		geocodedLat, geocodedLng, err := s.geocoder.Geocode(r.Context(), body.HospitalName)
		if err != nil {
			respondError(w, http.StatusUnprocessableEntity, "could not resolve hospital_name to a location, and no lat/lng was provided: "+err.Error())
			return
		}
		lat, lng = geocodedLat, geocodedLng
	}
	if !validLatLng(lat, lng) {
		respondError(w, http.StatusBadRequest, "resolved lat/lng out of range")
		return
	}

	var patientName *string
	if body.PatientName != "" {
		patientName = &body.PatientName
	}

	params := store.CreateRequestParams{
		CreatorUserID:          nil,
		RequesterPhone:         body.ContactPhone,
		IsProxyRequest:         true,
		PatientName:            patientName,
		HospitalAttendantPhone: &body.ContactPhone,
		HospitalName:           body.HospitalName,
		BloodGroup:             body.BloodGroup,
		BagsNeeded:             body.BagsNeeded,
		Lat:                    lat,
		Lng:                    lng,
		Source:                 models.RequestSourceExternal,
	}

	req, err := s.store.CreateBloodRequest(r.Context(), params)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "creating request: "+err.Error())
		return
	}

	s.notifyNearbyDonors(r, req)

	respondJSON(w, http.StatusCreated, newRequestResponse(req))
}
