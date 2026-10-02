// Package calling wraps Twilio Proxy's REST API to implement the
// privacy-masked calling flow: donor and requester each get a masked
// number that bridges to the other's real cellular number, and the
// bridge is torn down the moment "Mark as Completed" is tapped.
//
// This is Protocol B from the design doc (PSTN masked calling) used as
// the PRIMARY mechanism in the MVP -- it needs no WebRTC/coturn
// infrastructure at all, just a REST call, which is a much smaller lift
// for a first pilot. In-app WebRTC calling (Protocol A) is a v2 upgrade
// once you want to cut per-minute relay costs at volume.
package calling

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"net/url"
	"strings"
	"time"
)

const twilioBaseURL = "https://proxy.twilio.com/v1"

type TwilioClient struct {
	accountSID      string
	authToken       string
	proxyServiceSID string
	httpClient      *http.Client

	// disabled is true when Twilio credentials aren't configured. Instead
	// of failing requests, the client returns stub session/number values
	// so the rest of the match flow keeps working during local dev.
	disabled bool
}

func NewTwilioClient(accountSID, authToken, proxyServiceSID string) *TwilioClient {
	disabled := accountSID == "" || authToken == "" || proxyServiceSID == ""
	if disabled {
		log.Println("[calling] Twilio credentials not set -- masked calling is DISABLED (stub session/numbers will be used instead). See README for setup.")
	}
	return &TwilioClient{
		accountSID:      accountSID,
		authToken:       authToken,
		proxyServiceSID: proxyServiceSID,
		httpClient:      &http.Client{Timeout: 10 * time.Second},
		disabled:        disabled,
	}
}

// CreateSession opens a new Proxy session (one per matched request) that
// participants get added to.
func (c *TwilioClient) CreateSession(ctx context.Context, uniqueName string) (sessionSID string, err error) {
	if c.disabled {
		return "stub-session-" + uniqueName, nil
	}

	form := url.Values{"UniqueName": {uniqueName}}
	var out struct {
		SID string `json:"sid"`
	}
	if err := c.do(ctx, http.MethodPost, fmt.Sprintf("/Services/%s/Sessions", c.proxyServiceSID), form, &out); err != nil {
		return "", err
	}
	return out.SID, nil
}

// AddParticipant adds a real phone number to a session and returns the
// masked "proxy identifier" number that OTHER participants will see/dial
// to reach this person.
func (c *TwilioClient) AddParticipant(ctx context.Context, sessionSID, friendlyName, realE164Number string) (proxyIdentifier string, err error) {
	if c.disabled {
		return "+8809610" + friendlyName, nil
	}

	form := url.Values{
		"FriendlyName": {friendlyName},
		"Identifier":   {realE164Number},
	}
	var out struct {
		ProxyIdentifier string `json:"proxy_identifier"`
	}
	path := fmt.Sprintf("/Services/%s/Sessions/%s/Participants", c.proxyServiceSID, sessionSID)
	if err := c.do(ctx, http.MethodPost, path, form, &out); err != nil {
		return "", err
	}
	return out.ProxyIdentifier, nil
}

// CloseSession ends the Proxy session. Twilio automatically invalidates
// the masked number pairing once a session is closed, so neither party can
// call or be called through it again -- this is what enforces "calling
// option expires when donation is confirmed" from the design doc.
func (c *TwilioClient) CloseSession(ctx context.Context, sessionSID string) error {
	if c.disabled || strings.HasPrefix(sessionSID, "stub-session-") {
		return nil
	}

	form := url.Values{"Status": {"closed"}}
	path := fmt.Sprintf("/Services/%s/Sessions/%s", c.proxyServiceSID, sessionSID)
	return c.do(ctx, http.MethodPost, path, form, nil)
}

func (c *TwilioClient) do(ctx context.Context, method, path string, form url.Values, out any) error {
	req, err := http.NewRequestWithContext(ctx, method, twilioBaseURL+path, strings.NewReader(form.Encode()))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.SetBasicAuth(c.accountSID, c.authToken)

	resp, err := c.httpClient.Do(req)
	if err != nil {
		return fmt.Errorf("twilio request failed: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode >= 300 {
		return fmt.Errorf("twilio returned status %d for %s %s", resp.StatusCode, method, path)
	}
	if out != nil {
		if err := json.NewDecoder(resp.Body).Decode(out); err != nil {
			return fmt.Errorf("decoding twilio response: %w", err)
		}
	}
	return nil
}
