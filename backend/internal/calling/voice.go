package calling

import (
	"crypto/hmac"
	"crypto/sha1"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"sort"
	"strconv"
	"strings"
	"time"
)

var ErrVoiceDisabled = errors.New("Twilio Voice is not configured")

type VoiceClient struct {
	accountSID, authToken, apiKeySID, apiKeySecret string
	twimlAppSID, pushCredentialSID, webhookURL string
}

func NewVoiceClient(accountSID, authToken, apiKeySID, apiKeySecret, twimlAppSID, pushCredentialSID, webhookURL string) *VoiceClient {
	return &VoiceClient{accountSID, authToken, apiKeySID, apiKeySecret, twimlAppSID, pushCredentialSID, webhookURL}
}

func (c *VoiceClient) Enabled() bool {
	return c.accountSID != "" && c.authToken != "" && c.apiKeySID != "" && c.apiKeySecret != "" && c.twimlAppSID != "" && c.pushCredentialSID != "" && c.webhookURL != ""
}

func (c *VoiceClient) AccessToken(identity string, ttl time.Duration) (string, error) {
	if !c.Enabled() { return "", ErrVoiceDisabled }
	now := time.Now().Unix()
	header := map[string]any{"alg": "HS256", "cty": "twilio-fpa;v=1", "typ": "JWT"}
	payload := map[string]any{
		"iss": c.apiKeySID, "sub": c.accountSID, "jti": c.apiKeySID + "-" + strconv.FormatInt(now, 10), "iat": now, "exp": now + int64(ttl.Seconds()),
		"grants": map[string]any{
			"identity": identity,
			"voice": map[string]any{
				"incoming": map[string]any{"allow": true},
				"outgoing": map[string]any{"application_sid": c.twimlAppSID, "params": map[string]string{}},
				"push_credential_sid": c.pushCredentialSID,
			},
		},
	}
	h, _ := json.Marshal(header); p, _ := json.Marshal(payload)
	unsigned := base64.RawURLEncoding.EncodeToString(h) + "." + base64.RawURLEncoding.EncodeToString(p)
	mac := hmac.New(sha256.New, []byte(c.apiKeySecret)); _, _ = mac.Write([]byte(unsigned))
	return unsigned + "." + base64.RawURLEncoding.EncodeToString(mac.Sum(nil)), nil
}

// ValidWebhook verifies Twilio's signature against the exact public URL
// configured on the TwiML App and the sorted POST form fields.
func (c *VoiceClient) ValidWebhook(signature string, form map[string][]string) bool {
	if !c.Enabled() || signature == "" { return false }
	var b strings.Builder; b.WriteString(c.webhookURL)
	keys := make([]string, 0, len(form)); for key := range form { keys = append(keys, key) }; sort.Strings(keys)
	for _, key := range keys {
		values := append([]string(nil), form[key]...); sort.Strings(values)
		for _, value := range values { b.WriteString(key); b.WriteString(value) }
	}
	mac := hmac.New(sha1.New, []byte(c.authToken)); _, _ = mac.Write([]byte(b.String()))
	expected := base64.StdEncoding.EncodeToString(mac.Sum(nil))
	return hmac.Equal([]byte(expected), []byte(signature))
}

func VoiceIdentity(donorID string) string { return "donor_" + strings.ReplaceAll(donorID, "-", "") }
