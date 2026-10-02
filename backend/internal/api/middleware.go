package api

import (
	"context"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"

	"rokto-bondhu-backend/internal/models"
	"rokto-bondhu-backend/internal/store"
)

type ctxKey int

const identityCtxKey ctxKey = 0

// authIdentity is what requireAuth attaches to the request context after
// verifying a Firebase ID token. Donor is nil until the phone number has
// completed POST /api/v1/register.
type authIdentity struct {
	Phone string
	Donor *models.Donor
}

func getIdentity(r *http.Request) *authIdentity {
	id, _ := r.Context().Value(identityCtxKey).(*authIdentity)
	return id
}

// requireAuth verifies the Firebase phone-auth bearer token on every
// protected route and looks up the corresponding donor record (if any).
func (s *Server) requireAuth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		header := r.Header.Get("Authorization")
		if !strings.HasPrefix(header, "Bearer ") {
			respondError(w, http.StatusUnauthorized, "missing Authorization: Bearer <firebase-id-token> header")
			return
		}
		idToken := strings.TrimPrefix(header, "Bearer ")

		claims, err := s.verifier.VerifyIDToken(r.Context(), idToken)
		if err != nil {
			respondError(w, http.StatusUnauthorized, "invalid token: "+err.Error())
			return
		}

		identity := &authIdentity{Phone: claims.PhoneNumber}
		donor, err := s.store.GetDonorByPhone(r.Context(), claims.PhoneNumber)
		switch {
		case err == nil:
			identity.Donor = donor
		case err == store.ErrNotFound:
			// fine -- this phone number just hasn't hit /register yet.
		default:
			respondError(w, http.StatusInternalServerError, "looking up donor profile")
			return
		}

		ctx := context.WithValue(r.Context(), identityCtxKey, identity)
		next.ServeHTTP(w, r.WithContext(ctx))
	})
}

// requireExistingDonor gates routes that only make sense for a donor who
// has already completed registration.
func (s *Server) requireExistingDonor(next http.HandlerFunc) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		identity := getIdentity(r)
		if identity == nil || identity.Donor == nil {
			respondError(w, http.StatusNotFound, "no donor profile for this account yet -- call POST /api/v1/register first")
			return
		}
		next(w, r)
	})
}

// --- Rate limiting ---
//
// A simple in-memory token bucket per client IP. This resets if the
// process restarts and doesn't share state across multiple API replicas --
// both fine trade-offs for a single-instance MVP pilot (see roadmap
// Phase 9 for when to revisit this, e.g. moving it into Redis alongside
// the H3/Redis matching upgrade).

type bucket struct {
	tokens     float64
	lastRefill time.Time
}

type rateLimiter struct {
	mu      sync.Mutex
	buckets map[string]*bucket
}

func newRateLimiter() *rateLimiter {
	return &rateLimiter{buckets: make(map[string]*bucket)}
}

func (rl *rateLimiter) Allow(key string, ratePerMinute, burst float64) bool {
	rl.mu.Lock()
	defer rl.mu.Unlock()

	now := time.Now()
	b, ok := rl.buckets[key]
	if !ok {
		b = &bucket{tokens: burst, lastRefill: now}
		rl.buckets[key] = b
	}

	elapsedMinutes := now.Sub(b.lastRefill).Minutes()
	b.tokens += elapsedMinutes * ratePerMinute
	if b.tokens > burst {
		b.tokens = burst
	}
	b.lastRefill = now

	if b.tokens < 1 {
		return false
	}
	b.tokens--
	return true
}

func (s *Server) rateLimited(bucketPrefix string, ratePerMinute, burst float64, next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		key := bucketPrefix + ":" + clientIP(r)
		if !s.limiter.Allow(key, ratePerMinute, burst) {
			respondError(w, http.StatusTooManyRequests, "too many requests -- please wait a moment and try again")
			return
		}
		next(w, r)
	}
}

func clientIP(r *http.Request) string {
	if fwd := r.Header.Get("X-Forwarded-For"); fwd != "" {
		return strings.TrimSpace(strings.Split(fwd, ",")[0])
	}
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}
