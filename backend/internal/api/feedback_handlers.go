package api

import (
	"errors"
	"net/http"

	"rokto-bondhu-backend/internal/store"
)

type interactionFeedbackPayload struct {
	Respectful           bool `json:"respectful"`
	CommunicatedClearly  bool `json:"communicated_clearly"`
	Reliable             bool `json:"reliable"`
	WouldInteractAgain   bool `json:"would_interact_again"`
	PrivateSafetyConcern bool `json:"private_safety_concern"`
}

func (s *Server) handleSubmitInteractionFeedback(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	var body interactionFeedbackPayload
	if err := decodeJSON(r, &body); err != nil {
		respondError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	state, err := s.store.SubmitInteractionFeedback(
		r.Context(), r.PathValue("id"), identity.Donor.ID,
		store.InteractionFeedbackInput{
			Respectful:           body.Respectful,
			CommunicatedClearly:  body.CommunicatedClearly,
			Reliable:             body.Reliable,
			WouldInteractAgain:   body.WouldInteractAgain,
			PrivateSafetyConcern: body.PrivateSafetyConcern,
		},
	)
	if errors.Is(err, store.ErrFeedbackAlreadySubmitted) {
		respondError(w, http.StatusConflict, err.Error())
		return
	}
	if errors.Is(err, store.ErrNotFound) {
		respondError(w, http.StatusNotFound, "request not found")
		return
	}
	if errors.Is(err, store.ErrNotEligible) {
		respondError(w, http.StatusConflict, "feedback is available only to participants after both sides complete")
		return
	}
	if err != nil {
		respondError(w, http.StatusInternalServerError, "saving interaction feedback")
		return
	}
	respondJSON(w, http.StatusOK, matchStateResponse(state))
}
