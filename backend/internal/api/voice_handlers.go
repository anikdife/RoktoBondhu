package api

import (
    "encoding/xml"
    "errors"
    "net/http"
    "strings"
    "time"

    "rokto-bondhu-backend/internal/calling"
    "rokto-bondhu-backend/internal/store"
)

func (s *Server) handleVoiceToken(w http.ResponseWriter, r *http.Request) {
    identity := getIdentity(r)
    requestID := r.PathValue("id")
    if _, err := s.store.VoicePeer(r.Context(), requestID, identity.Donor.ID); err != nil {
        if errors.Is(err, store.ErrNotEligible) || errors.Is(err, store.ErrNotFound) {
            respondError(w, http.StatusForbidden, "calling is available only to the matched donor and requester")
            return
        }
        respondError(w, http.StatusInternalServerError, "authorizing call")
        return
    }
    token, err := s.voice.AccessToken(calling.VoiceIdentity(identity.Donor.ID), time.Hour)
    if err != nil {
        respondError(w, http.StatusServiceUnavailable, "in-app calling is not configured")
        return
    }
    respondJSON(w, http.StatusOK, map[string]string{"access_token": token, "request_id": requestID})
}

func (s *Server) handleVoiceWebhook(w http.ResponseWriter, r *http.Request) {
    if err := r.ParseForm(); err != nil || !s.voice.ValidWebhook(r.Header.Get("X-Twilio-Signature"), r.PostForm) {
        respondError(w, http.StatusForbidden, "invalid Twilio signature")
        return
    }
    callerIdentity := strings.TrimPrefix(r.PostForm.Get("From"), "client:")
    callerID, err := s.store.DonorIDFromVoiceIdentity(r.Context(), callerIdentity)
    if err != nil {
        respondError(w, http.StatusForbidden, "unknown caller")
        return
    }
    peerID, err := s.store.VoicePeer(r.Context(), r.PostForm.Get("request_id"), callerID)
    if err != nil {
        respondError(w, http.StatusForbidden, "call is no longer authorized")
        return
    }
    peerRole, err := s.store.VoiceRole(r.Context(), r.PostForm.Get("request_id"), peerID)
    if err != nil { respondError(w, http.StatusForbidden, "unknown recipient"); return }
    type parameter struct { Name string `xml:"name,attr"`; Value string `xml:"value,attr"` }
    type client struct { Identity string `xml:",chardata"`; Parameters []parameter `xml:"Parameter"` }
    type dial struct { Client client `xml:"Client"` }
    type response struct { XMLName xml.Name `xml:"Response"`; Dial dial `xml:"Dial"` }
    w.Header().Set("Content-Type", "application/xml")
    _ = xml.NewEncoder(w).Encode(response{Dial: dial{Client: client{Identity: calling.VoiceIdentity(peerID), Parameters: []parameter{{Name: "request_id", Value: r.PostForm.Get("request_id")}, {Name: "recipient_role", Value: peerRole}}}}})
}