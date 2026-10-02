package api

import (
	"log"
	"net/http"
	"os"
	"path/filepath"

	"rokto-bondhu-backend/internal/models"
)

var validBloodGroups = map[string]bool{
	"A+": true, "A-": true, "B+": true, "B-": true,
	"AB+": true, "AB-": true, "O+": true, "O-": true,
}

type donorResponse struct {
	ID                    string  `json:"id"`
	FullName              string  `json:"full_name"`
	PhoneNumber           string  `json:"phone_number"`
	BloodGroup            string  `json:"blood_group"`
	IsAvailable           bool    `json:"is_available"`
	Lat                   float64 `json:"lat"`
	Lng                   float64 `json:"lng"`
	DonationCount         int     `json:"donation_count"`
	CooldownDaysRemaining int     `json:"cooldown_days_remaining"`
}

func newDonorResponse(d *models.Donor) donorResponse {
	return donorResponse{
		ID:                    d.ID,
		FullName:              d.FullName,
		PhoneNumber:           d.PhoneNumber,
		BloodGroup:            d.BloodGroup,
		IsAvailable:           d.IsAvailable,
		Lat:                   d.Lat,
		Lng:                   d.Lng,
		DonationCount:         d.DonationCount,
		CooldownDaysRemaining: d.CooldownDaysRemaining(),
	}
}

type registerRequest struct {
	FullName   string  `json:"full_name"`
	BloodGroup string  `json:"blood_group"`
	Lat        float64 `json:"lat"`
	Lng        float64 `json:"lng"`
	FCMToken   string  `json:"fcm_token"`
}

func (s *Server) handleRegister(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	if identity == nil {
		respondError(w, http.StatusUnauthorized, "missing verified identity")
		return
	}

	var body registerRequest
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return
	}
	if body.FullName == "" {
		respondError(w, http.StatusBadRequest, "full_name is required")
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

	donor, err := s.store.UpsertDonorByPhone(r.Context(), identity.Phone, body.FullName, body.BloodGroup, body.Lat, body.Lng, body.FCMToken)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "saving donor profile: "+err.Error())
		return
	}
	respondJSON(w, http.StatusOK, newDonorResponse(donor))
}

func (s *Server) handleGetMe(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	respondJSON(w, http.StatusOK, newDonorResponse(identity.Donor))
}

type setAvailabilityRequest struct {
	IsAvailable bool    `json:"is_available"`
	Lat         float64 `json:"lat"`
	Lng         float64 `json:"lng"`
	FCMToken    string  `json:"fcm_token"`
}

func (s *Server) handleSetAvailability(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)

	var body setAvailabilityRequest
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return
	}
	if !validLatLng(body.Lat, body.Lng) {
		respondError(w, http.StatusBadRequest, "lat/lng out of range")
		return
	}

	if err := s.store.UpdateDonorStatus(r.Context(), identity.Donor.ID, body.IsAvailable, body.Lat, body.Lng, body.FCMToken); err != nil {
		respondError(w, http.StatusInternalServerError, "updating availability: "+err.Error())
		return
	}

	updated, err := s.store.GetDonorByID(r.Context(), identity.Donor.ID)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "reloading donor: "+err.Error())
		return
	}
	respondJSON(w, http.StatusOK, newDonorResponse(updated))
}

type updateLocationRequest struct {
	Lat      float64 `json:"lat"`
	Lng      float64 `json:"lng"`
	FCMToken string  `json:"fcm_token"`
}

func (s *Server) handleUpdateLocation(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	var body updateLocationRequest
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return
	}
	if !validLatLng(body.Lat, body.Lng) {
		respondError(w, http.StatusBadRequest, "lat/lng out of range")
		return
	}
	if err := s.store.UpdateDonorLocation(r.Context(), identity.Donor.ID, body.Lat, body.Lng, body.FCMToken); err != nil {
		respondError(w, http.StatusInternalServerError, "updating donor location: "+err.Error())
		return
	}
	updated, err := s.store.GetDonorByID(r.Context(), identity.Donor.ID)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "reloading donor: "+err.Error())
		return
	}
	respondJSON(w, http.StatusOK, newDonorResponse(updated))
}

type updateFCMTokenRequest struct {
	FCMToken string `json:"fcm_token"`
}

func (s *Server) handleUpdateFCMToken(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	var body updateFCMTokenRequest
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body: "+err.Error())
		return
	}
	if body.FCMToken == "" {
		respondError(w, http.StatusBadRequest, "fcm_token is required")
		return
	}
	if err := s.store.UpdateDonorFCMToken(r.Context(), identity.Donor.ID, body.FCMToken); err != nil {
		respondError(w, http.StatusInternalServerError, "updating notification token: "+err.Error())
		return
	}
	respondJSON(w, http.StatusOK, map[string]bool{"updated": true})
}

func validLatLng(lat, lng float64) bool {
	return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180
}
func (s *Server) handleDeleteAccount(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	donorID := identity.Donor.ID
	sessionSIDs, err := s.store.DeleteAccountData(r.Context(), donorID)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "deleting account data: "+err.Error())
		return
	}
	for _, sid := range sessionSIDs {
		if err := s.twilio.CloseSession(r.Context(), sid); err != nil {
			log.Printf("closing Twilio session %s after account deletion: %v", sid, err)
		}
	}
	if err := os.RemoveAll(filepath.Join(s.cfg.RequestDocumentDir, donorID)); err != nil {
		log.Printf("removing request documents after account deletion for donor %s: %v", donorID, err)
	}
	respondJSON(w, http.StatusOK, map[string]bool{"deleted": true})
}
