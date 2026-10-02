// Package auth verifies Firebase phone-auth ID tokens WITHOUT the
// firebase-admin SDK. This is a deliberate choice: the SDK pulls in a large
// dependency tree, and full verification is really just "check an RS256
// JWT signature against Google's rotating public certs" -- about 100 lines
// of stdlib crypto. See:
// https://firebase.google.com/docs/auth/admin/verify-id-tokens#verify_id_tokens_using_a_third-party_jwt_library
package auth

import (
	"context"
	"crypto"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strings"
	"sync"
	"time"
)

const googleCertsURL = "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com"

// Claims is the subset of a verified Firebase ID token we care about.
type Claims struct {
	Issuer      string `json:"iss"`
	Audience    string `json:"aud"`
	Subject     string `json:"sub"` // Firebase UID
	IssuedAt    int64  `json:"iat"`
	ExpiresAt   int64  `json:"exp"`
	PhoneNumber string `json:"phone_number"`
}

type FirebaseVerifier struct {
	projectID  string
	httpClient *http.Client

	mu        sync.RWMutex
	certs     map[string]*rsa.PublicKey
	fetchedAt time.Time
}

func NewFirebaseVerifier(projectID string) *FirebaseVerifier {
	return &FirebaseVerifier{
		projectID:  projectID,
		httpClient: &http.Client{Timeout: 10 * time.Second},
		certs:      make(map[string]*rsa.PublicKey),
	}
}

// VerifyIDToken validates the signature, issuer, audience and expiry of a
// Firebase phone-auth ID token and returns its claims.
func (v *FirebaseVerifier) VerifyIDToken(ctx context.Context, idToken string) (*Claims, error) {
	parts := strings.Split(idToken, ".")
	if len(parts) != 3 {
		return nil, errors.New("malformed token: expected 3 segments")
	}

	headerJSON, err := base64.RawURLEncoding.DecodeString(parts[0])
	if err != nil {
		return nil, fmt.Errorf("decoding header: %w", err)
	}
	var header struct {
		Alg string `json:"alg"`
		Kid string `json:"kid"`
	}
	if err := json.Unmarshal(headerJSON, &header); err != nil {
		return nil, fmt.Errorf("parsing header: %w", err)
	}
	if header.Alg != "RS256" {
		return nil, fmt.Errorf("unexpected signing algorithm %q", header.Alg)
	}
	if header.Kid == "" {
		return nil, errors.New("token header missing kid")
	}

	pubKey, err := v.getCert(ctx, header.Kid)
	if err != nil {
		return nil, fmt.Errorf("resolving signing key: %w", err)
	}

	sig, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil {
		return nil, fmt.Errorf("decoding signature: %w", err)
	}

	signingInput := parts[0] + "." + parts[1]
	hashed := sha256.Sum256([]byte(signingInput))
	if err := rsa.VerifyPKCS1v15(pubKey, crypto.SHA256, hashed[:], sig); err != nil {
		return nil, fmt.Errorf("signature verification failed: %w", err)
	}

	payloadJSON, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return nil, fmt.Errorf("decoding payload: %w", err)
	}
	var claims Claims
	if err := json.Unmarshal(payloadJSON, &claims); err != nil {
		return nil, fmt.Errorf("parsing claims: %w", err)
	}

	now := time.Now()
	expectedIssuer := "https://securetoken.google.com/" + v.projectID
	if claims.Issuer != expectedIssuer {
		return nil, fmt.Errorf("unexpected issuer %q", claims.Issuer)
	}
	if claims.Audience != v.projectID {
		return nil, fmt.Errorf("unexpected audience %q", claims.Audience)
	}
	if claims.Subject == "" {
		return nil, errors.New("token missing subject")
	}
	if time.Unix(claims.ExpiresAt, 0).Before(now) {
		return nil, errors.New("token expired")
	}
	// Small leeway for clock skew between the device and this server.
	if time.Unix(claims.IssuedAt, 0).After(now.Add(5 * time.Minute)) {
		return nil, errors.New("token issued in the future")
	}
	if claims.PhoneNumber == "" {
		return nil, errors.New("token has no phone_number claim -- was it issued by a phone-auth sign-in?")
	}

	return &claims, nil
}

// getCert returns the RSA public key for kid, refreshing Google's cert set
// if it's missing or the cache has expired (Google rotates these keys
// regularly, so we refetch at most once per hour).
func (v *FirebaseVerifier) getCert(ctx context.Context, kid string) (*rsa.PublicKey, error) {
	v.mu.RLock()
	key, ok := v.certs[kid]
	fresh := time.Since(v.fetchedAt) < time.Hour
	v.mu.RUnlock()
	if ok && fresh {
		return key, nil
	}

	if err := v.refreshCerts(ctx); err != nil {
		return nil, err
	}

	v.mu.RLock()
	defer v.mu.RUnlock()
	key, ok = v.certs[kid]
	if !ok {
		return nil, fmt.Errorf("no certificate found for kid %q", kid)
	}
	return key, nil
}

func (v *FirebaseVerifier) refreshCerts(ctx context.Context) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, googleCertsURL, nil)
	if err != nil {
		return err
	}

	resp, err := v.httpClient.Do(req)
	if err != nil {
		return fmt.Errorf("fetching google certs: %w", err)
	}
	defer resp.Body.Close()

	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return fmt.Errorf("reading google certs response: %w", err)
	}
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("google certs endpoint returned %d: %s", resp.StatusCode, string(body))
	}

	var raw map[string]string
	if err := json.Unmarshal(body, &raw); err != nil {
		return fmt.Errorf("parsing google certs response: %w", err)
	}

	newCerts := make(map[string]*rsa.PublicKey, len(raw))
	for kid, certPEM := range raw {
		block, _ := pem.Decode([]byte(certPEM))
		if block == nil {
			continue
		}
		cert, err := x509.ParseCertificate(block.Bytes)
		if err != nil {
			continue
		}
		pubKey, ok := cert.PublicKey.(*rsa.PublicKey)
		if !ok {
			continue
		}
		newCerts[kid] = pubKey
	}
	if len(newCerts) == 0 {
		return errors.New("no usable certificates found in google certs response")
	}

	v.mu.Lock()
	v.certs = newCerts
	v.fetchedAt = time.Now()
	v.mu.Unlock()
	return nil
}
