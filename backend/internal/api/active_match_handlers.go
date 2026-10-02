package api

import "net/http"

func (s *Server) handleListActiveDonorMatches(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	matches, err := s.store.ListActiveMatchesForDonor(r.Context(), identity.Donor.ID)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "loading active donor matches")
		return
	}
	out := make([]requestResponse, 0, len(matches))
	for i := range matches {
		out = append(out, newRequestResponse(&matches[i]))
	}
	respondJSON(w, http.StatusOK, out)
}
