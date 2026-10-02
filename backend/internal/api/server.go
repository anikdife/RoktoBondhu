// Package api wires the HTTP layer: routing, middleware, and request
// handlers. Everything lives in one package (rather than splitting
// handlers/middleware into separate packages) so the Server struct's
// dependencies (store, push, calling, geocoding, auth) are trivially
// shared without import-cycle gymnastics.
package api

import (
	"log"
	"net/http"
	"time"

	"rokto-bondhu-backend/internal/auth"
	"rokto-bondhu-backend/internal/calling"
	"rokto-bondhu-backend/internal/config"
	"rokto-bondhu-backend/internal/geo"
	"rokto-bondhu-backend/internal/notify"
	"rokto-bondhu-backend/internal/store"
)

type Server struct {
	cfg      *config.Config
	store    *store.Store
	fcm      *notify.FCMClient
	twilio   *calling.TwilioClient
	voice    *calling.VoiceClient
	geocoder *geo.Geocoder
	verifier *auth.FirebaseVerifier
	limiter  *rateLimiter
}

func NewServer(cfg *config.Config, st *store.Store, fcm *notify.FCMClient, twilio *calling.TwilioClient, voice *calling.VoiceClient, geocoder *geo.Geocoder, verifier *auth.FirebaseVerifier) *Server {
	return &Server{
		cfg:      cfg,
		store:    st,
		fcm:      fcm,
		twilio:   twilio,
		voice:    voice,
		geocoder: geocoder,
		verifier: verifier,
		limiter:  newRateLimiter(),
	}
}

// Routes builds the full HTTP handler tree. Uses Go 1.22's stdlib
// ServeMux method+wildcard routing (e.g. "POST /path/{id}"), so no router
// dependency is needed.
func (s *Server) Routes() http.Handler {
	mux := http.NewServeMux()

	mux.HandleFunc("GET /healthz", s.handleHealth)
	mux.HandleFunc("GET /privacy", s.handlePrivacy)
	mux.HandleFunc("GET /account-deletion", s.handleAccountDeletionPage)

	// Tailscale-only operational admin console, additionally protected by Basic Auth.
	adminOnly := s.requireTailscaleAdmin
	mux.Handle("GET /admin", adminOnly(http.HandlerFunc(s.handleAdminRedirect)))
	mux.Handle("GET /admin/{$}", adminOnly(http.HandlerFunc(s.handleAdminPage)))
	mux.Handle("GET /admin/api/facilities/missing-location", adminOnly(http.HandlerFunc(s.handleAdminMissingFacilityLocations)))
	mux.Handle("POST /admin/api/facilities/locations", adminOnly(http.HandlerFunc(s.handleAdminUpdateFacilityLocations)))
	mux.Handle("GET /admin/api/facilities/search", adminOnly(http.HandlerFunc(s.handleAdminFacilitySearch)))
	mux.Handle("GET /admin/api/unlisted-facilities", adminOnly(http.HandlerFunc(s.handleAdminUnlistedFacilityCandidates)))
	mux.Handle("POST /admin/api/unlisted-facilities/{id}/review", adminOnly(http.HandlerFunc(s.handleAdminReviewUnlistedFacilityCandidate)))

	// Donor / profile
	mux.Handle("POST /api/v1/register", s.requireAuth(http.HandlerFunc(s.handleRegister)))
	mux.Handle("GET /api/v1/donor/me", s.requireAuth(s.requireExistingDonor(s.handleGetMe)))
	mux.Handle("DELETE /api/v1/donor/me", s.requireAuth(s.requireExistingDonor(s.handleDeleteAccount)))
	mux.Handle("PATCH /api/v1/donor/availability", s.requireAuth(s.requireExistingDonor(s.handleSetAvailability)))
	mux.Handle("PATCH /api/v1/donor/location", s.requireAuth(s.requireExistingDonor(s.handleUpdateLocation)))
	mux.Handle("PATCH /api/v1/donor/fcm-token", s.requireAuth(s.requireExistingDonor(s.handleUpdateFCMToken)))

	// Canonical hospital directory autocomplete.
	mux.Handle("GET /api/v1/facilities/search", s.requireAuth(s.requireExistingDonor(s.handleSearchFacilities)))
	mux.Handle("GET /api/v1/facilities/areas", s.requireAuth(s.requireExistingDonor(s.handleSearchFacilityAreas)))
	mux.Handle("GET /api/v1/facilities/external-search", s.requireAuth(s.requireExistingDonor(s.rateLimited("external-facility-search", 10, 2, s.handleExternalFacilitySearch))))

	// Requests
	mux.Handle("POST /api/v1/requests", s.requireAuth(s.requireExistingDonor(s.rateLimited("create-request", 6, 6, s.handleCreateRequest))))
	mux.Handle("POST /api/v1/request-documents", s.requireAuth(s.requireExistingDonor(s.rateLimited("upload-request-document", 10, 4, s.handleUploadRequestDocument))))
	mux.Handle("GET /api/v1/requests/{id}/document", s.requireAuth(s.requireExistingDonor(s.handleGetRequestDocument)))
	mux.Handle("GET /api/v1/requests/nearby", s.requireAuth(s.requireExistingDonor(s.handleListNearby)))
	mux.Handle("GET /api/v1/requests/mine", s.requireAuth(s.requireExistingDonor(s.handleListMine)))
	mux.Handle("GET /api/v1/requests/active-matches", s.requireAuth(s.requireExistingDonor(s.handleListActiveDonorMatches)))
	mux.Handle("DELETE /api/v1/requests/{id}", s.requireAuth(s.requireExistingDonor(s.handleDeleteRequest)))
	mux.Handle("POST /api/v1/requests/{id}/accept", s.requireAuth(s.requireExistingDonor(s.handleAcceptRequest)))
	mux.Handle("POST /api/v1/requests/{id}/reopen", s.requireAuth(s.requireExistingDonor(s.handleReopenRequest)))
	mux.Handle("GET /api/v1/requests/{id}/match-state", s.requireAuth(s.requireExistingDonor(s.handleMatchState)))
	mux.Handle("POST /api/v1/requests/{id}/agree", s.requireAuth(s.requireExistingDonor(s.handleAgreeToDonate)))
	mux.Handle("POST /api/v1/requests/{id}/donor-status", s.requireAuth(s.requireExistingDonor(s.handleSetDonorStatus)))
	mux.Handle("POST /api/v1/requests/{id}/complete", s.requireAuth(s.requireExistingDonor(s.handleCompleteRequest)))
	mux.Handle("POST /api/v1/requests/{id}/feedback", s.requireAuth(s.requireExistingDonor(s.handleSubmitInteractionFeedback)))
	mux.Handle("GET /api/v1/requests/{id}/voice-token", s.requireAuth(s.requireExistingDonor(s.handleVoiceToken)))
	mux.HandleFunc("POST /api/v1/twilio/voice", s.handleVoiceWebhook)

	// Impact & Insights reporting (read-only aggregates over existing data;
	// see store/reports.go and report_handlers.go).
	mux.Handle("GET /api/v1/reports/me", s.requireAuth(s.requireExistingDonor(s.handleMyImpactReport)))
	mux.Handle("GET /api/v1/reports/community", s.requireAuth(s.requireExistingDonor(s.handleCommunityImpactReport)))

	// External ingestion (Google Form / Apps Script webhook -- see roadmap
	// Phase 7). Protected by a shared secret header instead of Firebase
	// auth, since the caller isn't an app user.
	mux.Handle("POST /api/v1/external-request", s.rateLimited("external-request", 20, 20, s.handleExternalIngest))

	return s.withLogging(mux)
}

func (s *Server) withLogging(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		next.ServeHTTP(w, r)
		log.Printf("%s %s (%s)", r.Method, r.URL.Path, time.Since(start))
	})
}
