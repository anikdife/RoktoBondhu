// Package config loads all runtime configuration from environment variables.
// Nothing is hardcoded so the same binary runs unchanged in Docker Compose,
// a bare Ubuntu server, or a developer's laptop.
package config

import (
	"fmt"
	"os"
	"strconv"
)

type Config struct {
	Port                     string
	DatabaseURL              string
	FirebaseProjectID        string
	GoogleServiceAccountFile string // FCM: path to a Firebase/GCP service account JSON key
	TwilioAccountSID         string
	TwilioAuthToken          string
	TwilioProxyServiceSID    string
	TwilioAPIKeySID          string
	TwilioAPIKeySecret       string
	TwilioTwiMLAppSID        string
	TwilioPushCredentialSID  string
	TwilioVoiceWebhookURL    string
	ExternalWebhookSecret    string
	RequestRadiusKM          float64
	RequestDocumentDir       string
	PrivacyOperatorName      string
	PrivacyContactEmail      string
	PublicBaseURL            string
	AdminPassword           string
	AdminTailscaleHost      string
	AdminTailscaleServeHost string
}

// Load reads config from the environment. Required fields fail fast so a
// misconfigured deployment doesn't silently limp along.
func Load() (*Config, error) {
	cfg := &Config{
		Port:                     getEnvDefault("PORT", "8080"),
		DatabaseURL:              os.Getenv("DATABASE_URL"),
		FirebaseProjectID:        os.Getenv("FIREBASE_PROJECT_ID"),
		GoogleServiceAccountFile: os.Getenv("GOOGLE_SERVICE_ACCOUNT_FILE"),
		TwilioAccountSID:         os.Getenv("TWILIO_ACCOUNT_SID"),
		TwilioAuthToken:          os.Getenv("TWILIO_AUTH_TOKEN"),
		TwilioProxyServiceSID:    os.Getenv("TWILIO_PROXY_SERVICE_SID"),
		TwilioAPIKeySID:          os.Getenv("TWILIO_API_KEY_SID"),
		TwilioAPIKeySecret:       os.Getenv("TWILIO_API_KEY_SECRET"),
		TwilioTwiMLAppSID:        os.Getenv("TWILIO_TWIML_APP_SID"),
		TwilioPushCredentialSID:  os.Getenv("TWILIO_PUSH_CREDENTIAL_SID"),
		TwilioVoiceWebhookURL:    os.Getenv("TWILIO_VOICE_WEBHOOK_URL"),
		ExternalWebhookSecret:    os.Getenv("EXTERNAL_WEBHOOK_SECRET"),
		RequestRadiusKM:          50.0,
		RequestDocumentDir:       getEnvDefault("REQUEST_DOCUMENT_DIR", "./data/request-documents"),
		PrivacyOperatorName:      getEnvDefault("PRIVACY_OPERATOR_NAME", "Md Aminul Islam"),
		PrivacyContactEmail:      getEnvDefault("PRIVACY_CONTACT_EMAIL", "privacy@scholarpath.au"),
		PublicBaseURL:            getEnvDefault("PUBLIC_BASE_URL", "https://rokto.scholarpath.au"),
		AdminPassword:           os.Getenv("ADMIN_PASSWORD"),
		AdminTailscaleHost:      getEnvDefault("ADMIN_TAILSCALE_HOST", "100.115.158.49"),
		AdminTailscaleServeHost: getEnvDefault("ADMIN_TAILSCALE_SERVE_HOST", "cognitive-2.taile07929.ts.net"),
	}

	if cfg.DatabaseURL == "" {
		return nil, fmt.Errorf("DATABASE_URL is required")
	}
	if cfg.FirebaseProjectID == "" {
		return nil, fmt.Errorf("FIREBASE_PROJECT_ID is required (needed to verify phone-auth ID tokens)")
	}

	if radiusStr := os.Getenv("REQUEST_RADIUS_KM"); radiusStr != "" {
		if v, err := strconv.ParseFloat(radiusStr, 64); err == nil {
			cfg.RequestRadiusKM = v
		}
	}

	// Twilio and the external webhook secret are optional in MVP mode:
	// - Empty Twilio creds -> calling package falls back to a logged
	//   no-op stub instead of failing (see internal/calling/twilio.go).
	// - Empty webhook secret -> external ingestion endpoint is disabled
	//   entirely until you set one (see handlers/external.go).

	return cfg, nil
}

func getEnvDefault(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}
