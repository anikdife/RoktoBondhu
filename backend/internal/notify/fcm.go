// Package notify sends push alerts via Firebase Cloud Messaging's HTTP v1
// API. Like the auth package, this intentionally avoids the firebase-admin
// SDK: a service-account OAuth2 flow is ~80 lines of stdlib crypto/http,
// and skipping the SDK keeps the binary small, which matters for a project
// that's also trying to keep its own APK under 5MB.
package notify

import (
	"bytes"
	"context"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"log"
	"net/http"
	"net/url"
	"os"
	"strings"
	"sync"
	"time"
)

const fcmScope = "https://www.googleapis.com/auth/firebase.messaging"

// serviceAccount mirrors the fields we need from a standard GCP/Firebase
// service account JSON key file.
type serviceAccount struct {
	ProjectID   string `json:"project_id"`
	ClientEmail string `json:"client_email"`
	PrivateKey  string `json:"private_key"`
	TokenURI    string `json:"token_uri"`
}

type FCMClient struct {
	projectID string
	email     string
	key       *rsa.PrivateKey
	tokenURI  string

	httpClient *http.Client

	mu          sync.Mutex
	accessToken string
	expiresAt   time.Time

	// disabled is true when no service account file was configured. Sends
	// are logged and skipped rather than erroring out, so the rest of the
	// app works in local/dev setups before you've created Firebase creds.
	disabled bool
}

// NewFCMClient loads a service account JSON key file. If path is empty,
// it returns a client in "disabled" mode that logs instead of sending.
func NewFCMClient(path string) (*FCMClient, error) {
	if path == "" {
		log.Println("[notify] GOOGLE_SERVICE_ACCOUNT_FILE not set -- push notifications are DISABLED (requests will still be created, donors just won't be pinged). See README for setup.")
		return &FCMClient{disabled: true, httpClient: &http.Client{Timeout: 10 * time.Second}}, nil
	}

	raw, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("reading service account file: %w", err)
	}
	var sa serviceAccount
	if err := json.Unmarshal(raw, &sa); err != nil {
		return nil, fmt.Errorf("parsing service account file: %w", err)
	}
	if sa.ClientEmail == "" || sa.PrivateKey == "" {
		return nil, errors.New("service account file missing client_email or private_key")
	}

	block, _ := pem.Decode([]byte(sa.PrivateKey))
	if block == nil {
		return nil, errors.New("could not decode PEM block in service account private_key")
	}
	parsed, err := x509.ParsePKCS8PrivateKey(block.Bytes)
	if err != nil {
		return nil, fmt.Errorf("parsing private key: %w", err)
	}
	rsaKey, ok := parsed.(*rsa.PrivateKey)
	if !ok {
		return nil, errors.New("service account private key is not RSA")
	}

	tokenURI := sa.TokenURI
	if tokenURI == "" {
		tokenURI = "https://oauth2.googleapis.com/token"
	}

	return &FCMClient{
		projectID:  sa.ProjectID,
		email:      sa.ClientEmail,
		key:        rsaKey,
		tokenURI:   tokenURI,
		httpClient: &http.Client{Timeout: 10 * time.Second},
	}, nil
}

// SendToTokens fans out a push notification to every device token,
// bounded to 20 concurrent HTTP calls so a burst to thousands of nearby
// donors doesn't open thousands of sockets at once. Failures for
// individual (e.g. stale/uninstalled) tokens are logged, not returned --
// one bad token should never block delivery to everyone else.
func (c *FCMClient) SendToTokens(ctx context.Context, tokens []string, title, body string, data map[string]string) {
	if c.disabled {
		log.Printf("[notify] (disabled) would have sent %q to %d devices", title, len(tokens))
		return
	}
	if len(tokens) == 0 {
		return
	}
	if data["type"] == "match_state_changed" {
		copyData := make(map[string]string, len(data)+2)
		for key, value := range data {
			copyData[key] = value
		}
		copyData["title"] = title
		copyData["body"] = body
		data = copyData
	}

	const maxConcurrency = 20
	sem := make(chan struct{}, maxConcurrency)
	var wg sync.WaitGroup

	for _, tok := range tokens {
		tok := tok
		wg.Add(1)
		sem <- struct{}{}
		go func() {
			defer wg.Done()
			defer func() { <-sem }()
			if err := c.sendOne(ctx, tok, title, body, data); err != nil {
				log.Printf("[notify] failed to send to token %s...: %v", truncate(tok, 8), err)
			}
		}()
	}
	wg.Wait()
}

func (c *FCMClient) sendOne(ctx context.Context, token, title, body string, data map[string]string) error {
	accessToken, err := c.getAccessToken(ctx)
	if err != nil {
		return fmt.Errorf("getting access token: %w", err)
	}

	message := map[string]any{
		"token": token,
		"data":  data,
		"android": map[string]any{
			"priority": "high",
		},
	}
	// State-change signals stay data-only so FirebaseMessagingService receives
	// them even while the app is backgrounded and can build the correct deep link.
	// Ordinary emergency broadcasts retain the OS-rendered notification payload.
	if data["type"] != "match_state_changed" {
		message["notification"] = map[string]string{"title": title, "body": body}
	}
	payload := map[string]any{"message": message}
	buf, err := json.Marshal(payload)
	if err != nil {
		return err
	}

	endpoint := fmt.Sprintf("https://fcm.googleapis.com/v1/projects/%s/messages:send", c.projectID)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, bytes.NewReader(buf))
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+accessToken)
	req.Header.Set("Content-Type", "application/json")

	resp, err := c.httpClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()

	if resp.StatusCode >= 300 {
		return fmt.Errorf("fcm returned status %d", resp.StatusCode)
	}
	return nil
}

// getAccessToken returns a cached OAuth2 bearer token, minting a new one
// via the JWT-bearer service-account flow when the cache is empty or about
// to expire.
func (c *FCMClient) getAccessToken(ctx context.Context) (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	if c.accessToken != "" && time.Now().Before(c.expiresAt) {
		return c.accessToken, nil
	}

	now := time.Now()
	header := map[string]string{"alg": "RS256", "typ": "JWT"}
	claims := map[string]any{
		"iss":   c.email,
		"scope": fcmScope,
		"aud":   c.tokenURI,
		"iat":   now.Unix(),
		"exp":   now.Add(time.Hour).Unix(),
	}

	headerJSON, _ := json.Marshal(header)
	claimsJSON, _ := json.Marshal(claims)
	signingInput := base64.RawURLEncoding.EncodeToString(headerJSON) + "." + base64.RawURLEncoding.EncodeToString(claimsJSON)

	sum := sha256.Sum256([]byte(signingInput))
	sig, err := rsa.SignPKCS1v15(rand.Reader, c.key, crypto.SHA256, sum[:])
	if err != nil {
		return "", fmt.Errorf("signing jwt: %w", err)
	}
	jwt := signingInput + "." + base64.RawURLEncoding.EncodeToString(sig)

	form := url.Values{
		"grant_type": {"urn:ietf:params:oauth:grant-type:jwt-bearer"},
		"assertion":  {jwt},
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.tokenURI, strings.NewReader(form.Encode()))
	if err != nil {
		return "", err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")

	resp, err := c.httpClient.Do(req)
	if err != nil {
		return "", fmt.Errorf("requesting oauth2 token: %w", err)
	}
	defer resp.Body.Close()

	var tokenResp struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&tokenResp); err != nil {
		return "", fmt.Errorf("decoding oauth2 response: %w", err)
	}
	if tokenResp.AccessToken == "" {
		return "", fmt.Errorf("oauth2 token endpoint returned status %d with no access_token", resp.StatusCode)
	}

	c.accessToken = tokenResp.AccessToken
	// Refresh 60s early to avoid using a token that expires mid-request.
	c.expiresAt = now.Add(time.Duration(tokenResp.ExpiresIn)*time.Second - 60*time.Second)

	return c.accessToken, nil
}

func truncate(s string, n int) string {
	if len(s) <= n {
		return s
	}
	return s[:n]
}
