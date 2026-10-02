// Handlers for the "Impact & Insights" reporting module: GET
// /api/v1/reports/me (My Impact, scoped to the signed-in donor) and GET
// /api/v1/reports/community (Community Impact, platform-wide aggregates).
//
// Both routes sit behind the same requireAuth + requireExistingDonor
// middleware every other authenticated route uses (see server.go), so a
// donor must be signed in and registered to see either report -- there is
// no new authorization mechanism here, and no donor can request another
// donor's personal report (handleMyImpactReport only ever reads
// getIdentity(r).Donor.ID, never a caller-supplied id).
package api

import (
	"net/http"
	"time"

	"rokto-bondhu-backend/internal/store"
)

// timeLayout matches the RFC3339 formatting already used for timestamps
// elsewhere in the API (see request_handlers.go's requestResponse mapping).
const timeLayout = "2006-01-02T15:04:05Z07:00"

// --- My Impact ---------------------------------------------------------

type monthCountResponse struct {
	Month string `json:"month"`
	Count int    `json:"count"`
}

type hospitalContributionResponse struct {
	HospitalName   string `json:"hospital_name"`
	MatchedCount   int    `json:"matched_count"`
	CompletedCount int    `json:"completed_count"`
}

type myImpactResponse struct {
	Donor struct {
		BloodGroup            string  `json:"blood_group"`
		IsAvailable           bool    `json:"is_available"`
		DonationCount         int     `json:"donation_count"`
		LastDonatedAt         *string `json:"last_donated_at,omitempty"`
		DaysSinceLastDonation *int    `json:"days_since_last_donation,omitempty"`
		CooldownDaysRemaining int     `json:"cooldown_days_remaining"`
		RegisteredAt          string  `json:"registered_at"`
	} `json:"donor"`

	Standing struct {
		OverallRank              int     `json:"overall_rank"`
		TotalDonors              int     `json:"total_donors"`
		OverallPercentile        float64 `json:"overall_percentile"`
		BloodGroupRank           int     `json:"blood_group_rank"`
		BloodGroupTotalDonors    int     `json:"blood_group_total_donors"`
		BloodGroupPercentile     float64 `json:"blood_group_percentile"`
		PlatformAverageDonations float64 `json:"platform_average_donations"`
		Tier                     string  `json:"tier"`
		NextTier                 *string `json:"next_tier,omitempty"`
		DonationsToNextTier      *int    `json:"donations_to_next_tier,omitempty"`
	} `json:"standing"`

	Activity struct {
		MatchedRequestCount        int     `json:"matched_request_count"`
		CompletedRequestCount      int     `json:"completed_request_count"`
		PendingMatchedCount        int     `json:"pending_matched_count"`
		MostRecentMatchedRequestAt *string `json:"most_recent_matched_request_at,omitempty"`
		TopHospital                *string `json:"top_hospital,omitempty"`
	} `json:"activity"`

	Hospitals []hospitalContributionResponse `json:"hospitals"`

	Trend struct {
		LastDonationMilestone    *string               `json:"last_donation_milestone,omitempty"`
		MonthlyMatchedRequests   []monthCountResponse `json:"monthly_matched_requests"`
		MonthlyCompletedRequests []monthCountResponse `json:"monthly_completed_requests"`
	} `json:"trend"`

	Notes map[string]string `json:"notes"`
}

func (s *Server) handleMyImpactReport(w http.ResponseWriter, r *http.Request) {
	identity := getIdentity(r)
	donor := identity.Donor

	report, err := s.store.PersonalImpact(r.Context(), donor.ID, donor.BloodGroup, donor.DonationCount)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "building your impact report: "+err.Error())
		return
	}

	var resp myImpactResponse
	resp.Donor.BloodGroup = donor.BloodGroup
	resp.Donor.IsAvailable = donor.IsAvailable
	resp.Donor.DonationCount = donor.DonationCount
	resp.Donor.CooldownDaysRemaining = donor.CooldownDaysRemaining()
	resp.Donor.RegisteredAt = donor.CreatedAt.Format(timeLayout)
	if donor.LastDonatedAt != nil {
		formatted := donor.LastDonatedAt.Format(timeLayout)
		resp.Donor.LastDonatedAt = &formatted
		days := int(time.Since(*donor.LastDonatedAt).Hours() / 24)
		resp.Donor.DaysSinceLastDonation = &days
	}

	resp.Standing.OverallRank = report.OverallRank
	resp.Standing.TotalDonors = report.TotalDonors
	resp.Standing.OverallPercentile = round1(report.OverallPercentile)
	resp.Standing.BloodGroupRank = report.BloodGroupRank
	resp.Standing.BloodGroupTotalDonors = report.BloodGroupTotalDonors
	resp.Standing.BloodGroupPercentile = round1(report.BloodGroupPercentile)
	resp.Standing.PlatformAverageDonations = round1(report.PlatformAverageDonations)
	resp.Standing.Tier = store.DonationTier(donor.DonationCount)
	resp.Standing.NextTier, resp.Standing.DonationsToNextTier = store.NextTierInfo(donor.DonationCount)

	resp.Activity.MatchedRequestCount = report.MatchedRequestCount
	resp.Activity.CompletedRequestCount = report.CompletedRequestCount
	resp.Activity.PendingMatchedCount = report.PendingMatchedCount
	if report.MostRecentMatchedRequestAt != nil {
		formatted := report.MostRecentMatchedRequestAt.Format(timeLayout)
		resp.Activity.MostRecentMatchedRequestAt = &formatted
	}

	for _, h := range report.Hospitals {
		resp.Hospitals = append(resp.Hospitals, hospitalContributionResponse{h.HospitalName, h.MatchedCount, h.CompletedCount})
	}
	if len(report.Hospitals) > 0 {
		top := report.Hospitals[0].HospitalName
		resp.Activity.TopHospital = &top
	}

	if donor.LastDonatedAt != nil {
		milestone := "First recorded donation on " + donor.LastDonatedAt.Format("2006-01-02")
		resp.Trend.LastDonationMilestone = &milestone
	}
	resp.Trend.MonthlyMatchedRequests = toMonthCountResponses(report.MonthlyMatchedRequests)
	resp.Trend.MonthlyCompletedRequests = toMonthCountResponses(report.MonthlyCompletedRequests)

	resp.Notes = map[string]string{
		"matched_requests":               "Requests currently linked to you as the matched donor (any status).",
		"most_recent_matched_request_at": "Based on when that request was created, not an exact match timestamp.",
		"hospitals":                      "Grouped by the hospital name exactly as entered on each request -- names are not normalized, so the same hospital typed differently may appear as separate entries.",
		"donation_trend":                 "Built from your matched/completed request activity, not from the donation_count counter -- a single past donation is shown as a milestone, not a fabricated history.",
	}
	if resp.Hospitals == nil {
		resp.Hospitals = []hospitalContributionResponse{}
	}

	respondJSON(w, http.StatusOK, resp)
}

func toMonthCountResponses(in []store.MonthCount) []monthCountResponse {
	out := make([]monthCountResponse, 0, len(in))
	for _, m := range in {
		out = append(out, monthCountResponse{m.Month, m.Count})
	}
	return out
}

// --- Community Impact ----------------------------------------------------

type bloodGroupCountResponse struct {
	BloodGroup string `json:"blood_group"`
	Count      int    `json:"count"`
}

type bloodGroupAvailabilityResponse struct {
	BloodGroup  string  `json:"blood_group"`
	Total       int     `json:"total"`
	Percent     float64 `json:"percent_of_donors"`
	Available   int     `json:"available"`
	Unavailable int     `json:"unavailable"`
}

type geoCellResponse struct {
	Lat   float64 `json:"lat"`
	Lng   float64 `json:"lng"`
	Count int     `json:"count"`
}

type dateCountResponse struct {
	Date  string `json:"date"`
	Count int    `json:"count"`
}

type hourCountResponse struct {
	Hour  int `json:"hour"`
	Count int `json:"count"`
}

type weekdayCountResponse struct {
	Weekday int `json:"weekday"` // 0=Sunday .. 6=Saturday
	Count   int `json:"count"`
}

type statusCountResponse struct {
	Status string `json:"status"`
	Count  int    `json:"count"`
}

type leaderboardEntryResponse struct {
	DisplayName   string `json:"display_name"`
	BloodGroup    string `json:"blood_group"`
	DonationCount int    `json:"donation_count"`
	Tier          string `json:"tier"`
}

type tierCountResponse struct {
	Tier  string `json:"tier"`
	Count int    `json:"count"`
}

type hospitalSummaryResponse struct {
	HospitalName   string `json:"hospital_name"`
	TotalCount     int    `json:"total_count"`
	PendingCount   int    `json:"pending_count"`
	CompletedCount int    `json:"completed_count"`
}

type bloodGroupMatchStatResponse struct {
	BloodGroup   string  `json:"blood_group"`
	Total        int     `json:"total"`
	Matched      int     `json:"matched"`
	MatchPercent float64 `json:"match_percent"`
}

type communityImpactResponse struct {
	FiltersApplied struct {
		BloodGroup   *string `json:"blood_group,omitempty"`
		Available    *bool   `json:"available,omitempty"`
		MinDonations *int    `json:"min_donations,omitempty"`
		MaxDonations *int    `json:"max_donations,omitempty"`
		Status       *string `json:"status,omitempty"`
	} `json:"filters_applied"`

	BloodGroupDistribution []bloodGroupAvailabilityResponse `json:"blood_group_distribution"`
	TotalDonors             int    `json:"total_donors"`
	MostRepresentedGroup    string `json:"most_represented_group"`
	LeastRepresentedGroup   string `json:"least_represented_group"`

	Demand struct {
		PendingByBloodGroup    []bloodGroupCountResponse `json:"pending_by_blood_group"`
		TotalPending           int                       `json:"total_pending"`
		TotalCompleted         int                       `json:"total_completed"`
		MostRequestedGroup     string                    `json:"most_requested_group"`
		RareGroupPending       []bloodGroupCountResponse `json:"rare_group_pending"`
		Note                   string                    `json:"note"`
	} `json:"demand"`

	Availability struct {
		TotalDonors         int                       `json:"total_donors"`
		Available           int                       `json:"available"`
		Unavailable         int                       `json:"unavailable"`
		AvailabilityPercent float64                   `json:"availability_percent"`
		ByBloodGroup        []bloodGroupCountResponse `json:"available_by_blood_group"`
	} `json:"availability"`

	DonorHeatmap   []geoCellResponse `json:"donor_heatmap"`
	RequestHeatmap []geoCellResponse `json:"request_heatmap"`
	HeatmapNote    string            `json:"heatmap_note"`

	RequestTrend struct {
		Daily         []dateCountResponse       `json:"daily"`
		Weekly        []dateCountResponse       `json:"weekly"`
		Monthly       []dateCountResponse       `json:"monthly"`
		ByBloodGroup  []bloodGroupCountResponse `json:"by_blood_group"`
		ByStatus      []statusCountResponse     `json:"by_status"`
	} `json:"request_trend"`

	PeakPeriods struct {
		ByHour                   []hourCountResponse       `json:"by_hour"`
		ByWeekday                []weekdayCountResponse    `json:"by_weekday"`
		BusiestHour              *int                      `json:"busiest_hour,omitempty"`
		QuietestHour             *int                      `json:"quietest_hour,omitempty"`
		BusiestWeekday           *int                      `json:"busiest_weekday,omitempty"`
		BloodGroupDuringPeakHour []bloodGroupCountResponse `json:"blood_group_during_peak_hour"`
		Timezone                 string                    `json:"timezone"`
	} `json:"peak_periods"`

	DonorProfile struct {
		YetToDonateCount         int                       `json:"yet_to_donate_count"`
		RecordedContributorCount int                       `json:"recorded_contributor_count"`
		YetToDonateByBloodGroup  []bloodGroupCountResponse `json:"yet_to_donate_by_blood_group"`
		RecordedByBloodGroup     []bloodGroupCountResponse `json:"recorded_by_blood_group"`
		YetToDonateAvailable     int                       `json:"yet_to_donate_available"`
		RecordedAvailable        int                       `json:"recorded_available"`
	} `json:"donor_profile"`

	NewRegistrations struct {
		Daily                  []dateCountResponse       `json:"daily"`
		Weekly                 []dateCountResponse       `json:"weekly"`
		Monthly                []dateCountResponse       `json:"monthly"`
		ThisPeriod             int                       `json:"this_period"`
		PreviousPeriod         int                       `json:"previous_period"`
		ByBloodGroup           []bloodGroupCountResponse `json:"by_blood_group"`
		Available              int                       `json:"available"`
		Unavailable            int                       `json:"unavailable"`
	} `json:"new_registrations"`

	Leaderboard struct {
		Top                   []leaderboardEntryResponse            `json:"top"`
		TopByBloodGroup       map[string][]leaderboardEntryResponse `json:"top_by_blood_group"`
		PlatformAverage       float64                                `json:"platform_average_donations"`
		Median                float64                                `json:"median_donations"`
		TierDistribution      []tierCountResponse                    `json:"tier_distribution"`
		PrivacyNote           string                                 `json:"privacy_note"`
	} `json:"leaderboard"`

	RequestStatus struct {
		Total     int                     `json:"total"`
		ByStatus  []statusCountResponse `json:"by_status"`
	} `json:"request_status"`

	Hospitals struct {
		Top  []hospitalSummaryResponse `json:"top"`
		Note string                    `json:"note"`
	} `json:"hospitals"`

	Matching struct {
		TotalRequests           int                           `json:"total_requests"`
		MatchedRequests         int                           `json:"matched_requests"`
		UnmatchedRequests       int                           `json:"unmatched_requests"`
		MatchRatePercent        float64                       `json:"match_rate_percent"`
		CompletedMatchedCount   int                           `json:"completed_matched_count"`
		PendingMatchedCount     int                           `json:"pending_matched_count"`
		DistinctMatchedDonors   int                           `json:"distinct_matched_donors"`
		RequestsPerMatchedDonor float64                       `json:"requests_per_matched_donor"`
		ByBloodGroup            []bloodGroupMatchStatResponse `json:"by_blood_group"`
		Note                    string                        `json:"note"`
	} `json:"matching"`
}

func (s *Server) handleCommunityImpactReport(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	filters := store.CommunityFilters{}

	if v := q.Get("blood_group"); v != "" {
		if !validBloodGroups[v] {
			respondError(w, http.StatusBadRequest, "blood_group must be one of A+, A-, B+, B-, AB+, AB-, O+, O-")
			return
		}
		filters.BloodGroup = &v
	}
	if v := q.Get("available"); v != "" {
		b := v == "true"
		if v != "true" && v != "false" {
			respondError(w, http.StatusBadRequest, "available must be 'true' or 'false'")
			return
		}
		filters.Available = &b
	}
	if v := q.Get("status"); v != "" {
		if !validRequestStatuses[v] {
			respondError(w, http.StatusBadRequest, "status must be one of PENDING, MATCHED, COMPLETED, EXPIRED, CANCELLED")
			return
		}
		filters.RequestStatus = &v
	}
	if v := q.Get("min_donations"); v != "" {
		n, ok := parseNonNegativeInt(v)
		if !ok {
			respondError(w, http.StatusBadRequest, "min_donations must be a non-negative integer")
			return
		}
		filters.MinDonations = &n
	}
	if v := q.Get("max_donations"); v != "" {
		n, ok := parseNonNegativeInt(v)
		if !ok {
			respondError(w, http.StatusBadRequest, "max_donations must be a non-negative integer")
			return
		}
		filters.MaxDonations = &n
	}

	report, err := s.store.CommunityImpact(r.Context(), filters)
	if err != nil {
		respondError(w, http.StatusInternalServerError, "building community impact report: "+err.Error())
		return
	}

	var resp communityImpactResponse
	resp.FiltersApplied.BloodGroup = filters.BloodGroup
	resp.FiltersApplied.Available = filters.Available
	resp.FiltersApplied.MinDonations = filters.MinDonations
	resp.FiltersApplied.MaxDonations = filters.MaxDonations
	resp.FiltersApplied.Status = filters.RequestStatus

	resp.TotalDonors = report.TotalDonors
	resp.MostRepresentedGroup = report.MostRepresentedGroup
	resp.LeastRepresentedGroup = report.LeastRepresentedGroup
	for _, b := range report.BloodGroupDistribution {
		percent := 0.0
		if report.TotalDonors > 0 {
			percent = round1(float64(b.Total) / float64(report.TotalDonors) * 100)
		}
		resp.BloodGroupDistribution = append(resp.BloodGroupDistribution, bloodGroupAvailabilityResponse{
			BloodGroup: b.BloodGroup, Total: b.Total, Percent: percent, Available: b.Available, Unavailable: b.Unavailable,
		})
	}

	resp.Demand.PendingByBloodGroup = toBloodGroupCountResponses(report.PendingByBloodGroup)
	resp.Demand.TotalPending = report.TotalPendingRequests
	resp.Demand.TotalCompleted = report.TotalCompletedRequests
	resp.Demand.MostRequestedGroup = report.MostRequestedGroup
	resp.Demand.RareGroupPending = toBloodGroupCountResponses(report.RareGroupPending)
	resp.Demand.Note = "Current demand is calculated from active (pending) blood requests. Hospital blood inventory is not currently tracked by this application."

	resp.Availability.TotalDonors = report.TotalDonors
	resp.Availability.Available = report.AvailableDonors
	resp.Availability.Unavailable = report.UnavailableDonors
	resp.Availability.AvailabilityPercent = round1(report.AvailabilityPercent)
	resp.Availability.ByBloodGroup = toBloodGroupCountResponses(report.AvailableByBloodGroup)

	for _, c := range report.DonorHeatmap {
		resp.DonorHeatmap = append(resp.DonorHeatmap, geoCellResponse{c.Lat, c.Lng, c.Count})
	}
	for _, c := range report.RequestHeatmap {
		resp.RequestHeatmap = append(resp.RequestHeatmap, geoCellResponse{c.Lat, c.Lng, c.Count})
	}
	resp.HeatmapNote = "Locations are grouped into ~11km grid cells and cells with a single donor are omitted -- no individual donor or requester location is ever shown."

	resp.RequestTrend.Daily = toDateCountResponses(report.RequestsDaily)
	resp.RequestTrend.Weekly = toDateCountResponses(report.RequestsWeekly)
	resp.RequestTrend.Monthly = toDateCountResponses(report.RequestsMonthly)
	resp.RequestTrend.ByBloodGroup = toBloodGroupCountResponses(report.RequestsByBloodGroup)
	resp.RequestTrend.ByStatus = toStatusCountResponses(report.RequestsByStatus)

	for _, h := range report.RequestsByHour {
		resp.PeakPeriods.ByHour = append(resp.PeakPeriods.ByHour, hourCountResponse{h.Hour, h.Count})
	}
	for _, wd := range report.RequestsByWeekday {
		resp.PeakPeriods.ByWeekday = append(resp.PeakPeriods.ByWeekday, weekdayCountResponse{wd.Weekday, wd.Count})
	}
	resp.PeakPeriods.BusiestHour = report.BusiestHour
	resp.PeakPeriods.QuietestHour = report.QuietestHour
	resp.PeakPeriods.BusiestWeekday = report.BusiestWeekday
	resp.PeakPeriods.BloodGroupDuringPeakHour = toBloodGroupCountResponses(report.BloodGroupDuringPeakHour)
	resp.PeakPeriods.Timezone = report.Timezone

	resp.DonorProfile.YetToDonateCount = report.YetToDonateCount
	resp.DonorProfile.RecordedContributorCount = report.RecordedContributorCount
	resp.DonorProfile.YetToDonateByBloodGroup = toBloodGroupCountResponses(report.YetToDonateByBloodGroup)
	resp.DonorProfile.RecordedByBloodGroup = toBloodGroupCountResponses(report.RecordedByBloodGroup)
	resp.DonorProfile.YetToDonateAvailable = report.YetToDonateAvailable
	resp.DonorProfile.RecordedAvailable = report.RecordedAvailable

	resp.NewRegistrations.Daily = toDateCountResponses(report.RegistrationsDaily)
	resp.NewRegistrations.Weekly = toDateCountResponses(report.RegistrationsWeekly)
	resp.NewRegistrations.Monthly = toDateCountResponses(report.RegistrationsMonthly)
	resp.NewRegistrations.ThisPeriod = report.RegistrationsThisPeriod
	resp.NewRegistrations.PreviousPeriod = report.RegistrationsPreviousPeriod
	resp.NewRegistrations.ByBloodGroup = toBloodGroupCountResponses(report.NewDonorsByBloodGroup)
	resp.NewRegistrations.Available = report.NewDonorsAvailable
	resp.NewRegistrations.Unavailable = report.NewDonorsUnavailable

	for _, e := range report.TopDonors {
		resp.Leaderboard.Top = append(resp.Leaderboard.Top, leaderboardEntryResponse{e.DisplayName, e.BloodGroup, e.DonationCount, e.Tier})
	}
	resp.Leaderboard.TopByBloodGroup = map[string][]leaderboardEntryResponse{}
	for bg, entries := range report.TopDonorsByBloodGroup {
		for _, e := range entries {
			resp.Leaderboard.TopByBloodGroup[bg] = append(resp.Leaderboard.TopByBloodGroup[bg], leaderboardEntryResponse{e.DisplayName, e.BloodGroup, e.DonationCount, e.Tier})
		}
	}
	resp.Leaderboard.PlatformAverage = round1(report.PlatformAverageDonations)
	resp.Leaderboard.Median = round1(report.MedianDonations)
	for _, t := range report.TierDistribution {
		resp.Leaderboard.TierDistribution = append(resp.Leaderboard.TierDistribution, tierCountResponse{t.Tier, t.Count})
	}
	resp.Leaderboard.PrivacyNote = "Names are shown as first name plus surname initial only. Phone numbers and precise locations are never included."

	resp.RequestStatus.Total = report.TotalRequests
	resp.RequestStatus.ByStatus = toStatusCountResponses(report.StatusBreakdown)

	for _, h := range report.TopHospitals {
		resp.Hospitals.Top = append(resp.Hospitals.Top, hospitalSummaryResponse{h.HospitalName, h.TotalCount, h.PendingCount, h.CompletedCount})
	}
	resp.Hospitals.Note = "Hospital names are based on free-text entered when each request was created and may contain naming variations for the same hospital."

	resp.Matching.TotalRequests = report.MatchedRequests + report.UnmatchedRequests
	resp.Matching.MatchedRequests = report.MatchedRequests
	resp.Matching.UnmatchedRequests = report.UnmatchedRequests
	resp.Matching.MatchRatePercent = round1(report.MatchRatePercent)
	resp.Matching.CompletedMatchedCount = report.CompletedMatchedCount
	resp.Matching.PendingMatchedCount = report.PendingMatchedCount
	resp.Matching.DistinctMatchedDonors = report.DistinctMatchedDonors
	resp.Matching.RequestsPerMatchedDonor = round1(report.RequestsPerMatchedDonor)
	for _, m := range report.MatchByBloodGroup {
		percent := 0.0
		if m.Total > 0 {
			percent = round1(float64(m.Matched) / float64(m.Total) * 100)
		}
		resp.Matching.ByBloodGroup = append(resp.Matching.ByBloodGroup, bloodGroupMatchStatResponse{m.BloodGroup, m.Total, m.Matched, percent})
	}
	resp.Matching.Note = "These are current-state counts (as of now), not measured matching duration or donor response time -- the existing schema doesn't store per-stage timestamps needed for that."

	respondJSON(w, http.StatusOK, resp)
}

func toBloodGroupCountResponses(in []store.BloodGroupCount) []bloodGroupCountResponse {
	out := make([]bloodGroupCountResponse, 0, len(in))
	for _, b := range in {
		out = append(out, bloodGroupCountResponse{b.BloodGroup, b.Count})
	}
	return out
}

func toDateCountResponses(in []store.DateCount) []dateCountResponse {
	out := make([]dateCountResponse, 0, len(in))
	for _, d := range in {
		out = append(out, dateCountResponse{d.Date, d.Count})
	}
	return out
}

func toStatusCountResponses(in []store.StatusCount) []statusCountResponse {
	out := make([]statusCountResponse, 0, len(in))
	for _, st := range in {
		out = append(out, statusCountResponse{st.Status, st.Count})
	}
	return out
}

var validRequestStatuses = map[string]bool{
	"PENDING": true, "MATCHED": true, "COMPLETED": true, "EXPIRED": true, "CANCELLED": true,
}

func parseNonNegativeInt(s string) (int, bool) {
	n := 0
	if s == "" {
		return 0, false
	}
	for _, c := range s {
		if c < '0' || c > '9' {
			return 0, false
		}
		n = n*10 + int(c-'0')
	}
	return n, true
}

func round1(v float64) float64 {
	return float64(int(v*10+0.5)) / 10
}
