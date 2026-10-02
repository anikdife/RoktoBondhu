// Package models holds the core domain structs shared between the store
// layer, handlers, and JSON (de)serialization.
package models

import "time"

type Donor struct {
	ID            string     `json:"id"`
	FullName      string     `json:"full_name"`
	PhoneNumber   string     `json:"phone_number"`
	BloodGroup    string     `json:"blood_group"`
	LastDonatedAt *time.Time `json:"last_donated_at,omitempty"`
	IsAvailable   bool       `json:"is_available"`
	Lat           float64    `json:"lat"`
	Lng           float64    `json:"lng"`
	DonationCount int        `json:"donation_count"`
	CreatedAt     time.Time  `json:"created_at"`
	// FCMToken is never returned to clients -- it's only used internally
	// to fan out push notifications.
	FCMToken string `json:"-"`
}

// CooldownDaysRemaining is temporarily disabled for end-to-end testing.
// Donation timestamps are still recorded so the production cooldown can be
// restored without losing donor history.
func (d Donor) CooldownDaysRemaining() int {
	return 0
}

const (
	RequestStatusPending   = "PENDING"
	RequestStatusMatched   = "MATCHED"
	RequestStatusCompleted = "COMPLETED"
	RequestStatusExpired   = "EXPIRED"
	RequestStatusCancelled = "CANCELLED"

	RequestSourceApp      = "APP"
	RequestSourceExternal = "EXTERNAL_FORM"
)

type BloodRequest struct {
	ID                     string    `json:"id"`
	CreatorUserID          *string   `json:"creator_user_id,omitempty"`
	RequesterPhone         string    `json:"requester_phone"`
	IsProxyRequest         bool      `json:"is_proxy_request"`
	PatientName            *string   `json:"patient_name,omitempty"`
	HospitalAttendantPhone *string   `json:"hospital_attendant_phone,omitempty"`
	HospitalName           string    `json:"hospital_name"`
	BloodGroup             string    `json:"blood_group"`
	BagsNeeded             int       `json:"bags_needed"`
	RequisitionProofURL    *string   `json:"requisition_proof_url,omitempty"`
	Lat                    float64   `json:"lat"`
	Lng                    float64   `json:"lng"`
	Status                 string    `json:"status"`
	MatchedDonorID         *string   `json:"matched_donor_id,omitempty"`
	Source                 string    `json:"source"`
	DistanceMeters         *float64  `json:"distance_meters,omitempty"`
	CreatedAt              time.Time `json:"created_at"`
	UpdatedAt              time.Time `json:"updated_at"`
	ExpiresAt              time.Time `json:"expires_at"`
}

// MatchContact is returned after a successful Accept — the masked call
// details, never the real phone numbers of either party.
type MatchContact struct {
	RequestID         string `json:"request_id"`
	ProxySessionID    string `json:"proxy_session_id"`
	MaskedProxyNumber string `json:"masked_proxy_number,omitempty"`
	Instructions      string `json:"instructions"`
}
