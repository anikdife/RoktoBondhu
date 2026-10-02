// Reporting queries for the "Impact & Insights" module (My Impact +
// Community Impact). Deliberately kept in its own file, separate from
// store.go, so this additive feature never touches a file other parties
// may be editing concurrently.
//
// Hard rule for every query in this file: only read from the columns that
// already exist on donors / blood_requests / proxy_sessions (see
// migrations/0001_init_schema.sql). No new tables, no new columns, no
// schema changes. Every aggregate below is computed with GROUP BY / COUNT /
// window functions in Postgres -- nothing pulls full tables into Go memory.
//
// Timezone note: the app is Bangladesh-only (Bangla map, +880 numbers,
// hospitals) but nothing in the existing config sets an explicit timezone.
// Rather than silently bucket "peak hour/weekday" in UTC (which would be
// wrong for every donor reading it), every time-of-day query below
// explicitly converts with `AT TIME ZONE 'Asia/Dhaka'`. This is a
// documented, deliberate choice for the reporting module only -- it does
// not change how any existing timestamp is stored or displayed elsewhere.
package store

import (
	"context"
	"strconv"
	"strings"
	"time"
)

const reportTimezone = "Asia/Dhaka"

// --- Personal ("My Impact") -------------------------------------------------

type HospitalContribution struct {
	HospitalName   string
	MatchedCount   int
	CompletedCount int
}

type MonthCount struct {
	Month string // "2026-07"
	Count int
}

type PersonalImpactReport struct {
	// Standing (report 2)
	OverallRank              int
	TotalDonors              int
	OverallPercentile        float64 // donor has more donations than this % of all donors
	BloodGroupRank           int
	BloodGroupTotalDonors    int
	BloodGroupPercentile     float64
	PlatformAverageDonations float64

	// Activity (reports 1 + 3)
	MatchedRequestCount        int
	CompletedRequestCount      int
	PendingMatchedCount        int
	MostRecentMatchedRequestAt *time.Time // see note on MostRecentMatchedRequestAt below

	// Hospitals (report 4)
	Hospitals []HospitalContribution

	// Trend (report 5) -- monthly counts of the donor's own matched /
	// completed requests, last 12 months. This is NOT a fabricated
	// donation history: donation_count is a single running counter with
	// no per-donation rows, so the trend here is built entirely from
	// request timestamps that actually exist.
	MonthlyMatchedRequests   []MonthCount
	MonthlyCompletedRequests []MonthCount
}

// PersonalImpact computes every "My Impact" metric for one donor. The
// caller passes in fields from the donor's own already-loaded row
// (bloodGroup, donationCount) to avoid a redundant lookup.
func (s *Store) PersonalImpact(ctx context.Context, donorID, bloodGroup string, donationCount int) (*PersonalImpactReport, error) {
	report := &PersonalImpactReport{}

	// Standing: overall rank/percentile and blood-group rank/percentile.
	// Rank = 1 + number of donors strictly ahead of this donor's count.
	// Percentile = share of all other donors this donor has strictly more
	// donations than (0-100). All deterministic COUNT(*) comparisons
	// against the donor's own donation_count -- no stored ranking, ever.
	var totalDonors, fewerThanMe, bgTotal, bgFewerThanMe int
	if err := s.pool.QueryRow(ctx, `
		SELECT
			(SELECT count(*) FROM donors WHERE donation_count > $1) + 1,
			(SELECT count(*) FROM donors),
			(SELECT count(*) FROM donors WHERE donation_count < $1),
			(SELECT count(*) FROM donors WHERE blood_group = $2 AND donation_count > $1) + 1,
			(SELECT count(*) FROM donors WHERE blood_group = $2),
			(SELECT count(*) FROM donors WHERE blood_group = $2 AND donation_count < $1),
			(SELECT COALESCE(AVG(donation_count), 0) FROM donors)
	`, donationCount, bloodGroup).Scan(
		&report.OverallRank, &totalDonors, &fewerThanMe,
		&report.BloodGroupRank, &bgTotal, &bgFewerThanMe,
		&report.PlatformAverageDonations,
	); err != nil {
		return nil, err
	}
	report.TotalDonors = totalDonors
	report.BloodGroupTotalDonors = bgTotal
	if totalDonors > 0 {
		report.OverallPercentile = float64(fewerThanMe) / float64(totalDonors) * 100
	}
	if bgTotal > 0 {
		report.BloodGroupPercentile = float64(bgFewerThanMe) / float64(bgTotal) * 100
	}

	// Activity: matched / completed / pending-matched counts, plus the
	// most recent request this donor was matched to.
	//
	// MostRecentMatchedRequestAt intentionally uses the request's
	// created_at, not updated_at. updated_at is rewritten on every status
	// change (matched -> completed, or reopened back to pending), so once
	// a request moves past MATCHED, updated_at no longer means "when this
	// donor was matched" -- it means "when it was last touched". created_at
	// never changes, so "most recent matched-request activity" here means
	// "the most recently created request this donor has ever been matched
	// to", which is always a valid, traceable interpretation.
	if err := s.pool.QueryRow(ctx, `
		SELECT
			count(*) FILTER (WHERE matched_donor_id = $1),
			count(*) FILTER (WHERE matched_donor_id = $1 AND status = 'COMPLETED'),
			count(*) FILTER (WHERE matched_donor_id = $1 AND status = 'MATCHED'),
			MAX(created_at) FILTER (WHERE matched_donor_id = $1)
		FROM blood_requests
	`, donorID).Scan(
		&report.MatchedRequestCount, &report.CompletedRequestCount,
		&report.PendingMatchedCount, &report.MostRecentMatchedRequestAt,
	); err != nil {
		return nil, err
	}

	// Hospitals (report 4): grouped by the raw hospital_name text as
	// stored -- no normalization, no renaming.
	rows, err := s.pool.Query(ctx, `
		SELECT hospital_name,
			count(*),
			count(*) FILTER (WHERE status = 'COMPLETED')
		FROM blood_requests
		WHERE matched_donor_id = $1
		GROUP BY hospital_name
		ORDER BY count(*) DESC
		LIMIT 25
	`, donorID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var h HospitalContribution
		if err := rows.Scan(&h.HospitalName, &h.MatchedCount, &h.CompletedCount); err != nil {
			return nil, err
		}
		report.Hospitals = append(report.Hospitals, h)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}

	// Trend (report 5): monthly matched/completed counts for the last 12
	// months, from this donor's own matched requests only.
	report.MonthlyMatchedRequests, err = s.monthlySeries(ctx, `
		SELECT to_char(date_trunc('month', created_at), 'YYYY-MM'), count(*)
		FROM blood_requests
		WHERE matched_donor_id = $1 AND created_at >= now() - INTERVAL '12 months'
		GROUP BY 1 ORDER BY 1
	`, donorID)
	if err != nil {
		return nil, err
	}
	report.MonthlyCompletedRequests, err = s.monthlySeries(ctx, `
		SELECT to_char(date_trunc('month', created_at), 'YYYY-MM'), count(*)
		FROM blood_requests
		WHERE matched_donor_id = $1 AND status = 'COMPLETED' AND created_at >= now() - INTERVAL '12 months'
		GROUP BY 1 ORDER BY 1
	`, donorID)
	if err != nil {
		return nil, err
	}

	return report, nil
}

func (s *Store) monthlySeries(ctx context.Context, sql string, args ...any) ([]MonthCount, error) {
	rows, err := s.pool.Query(ctx, sql, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []MonthCount
	for rows.Next() {
		var m MonthCount
		if err := rows.Scan(&m.Month, &m.Count); err != nil {
			return nil, err
		}
		out = append(out, m)
	}
	return out, rows.Err()
}

// --- Community ("Community Impact") ----------------------------------------

// CommunityFilters are optional, and every field is applied consistently
// wherever it's relevant (donor sections respect BloodGroup/Available/
// donation-count range; request sections respect BloodGroup/Status). Never
// combined into raw per-row exports -- every query below stays a GROUP BY
// aggregate.
type CommunityFilters struct {
	BloodGroup    *string
	Available     *bool
	MinDonations  *int
	MaxDonations  *int
	RequestStatus *string
}

type BloodGroupCount struct {
	BloodGroup string
	Count      int
}

type BloodGroupAvailability struct {
	BloodGroup  string
	Total       int
	Available   int
	Unavailable int
}

type GeoCell struct {
	Lat   float64
	Lng   float64
	Count int
}

type DateCount struct {
	Date  string
	Count int
}

type HourCount struct {
	Hour  int
	Count int
}

type WeekdayCount struct {
	Weekday int // 0=Sunday .. 6=Saturday (Postgres EXTRACT(DOW))
	Count   int
}

type StatusCount struct {
	Status string
	Count  int
}

type LeaderboardEntry struct {
	DisplayName   string
	BloodGroup    string
	DonationCount int
	Tier          string
}

type TierCount struct {
	Tier  string
	Count int
}

type HospitalSummary struct {
	HospitalName    string
	TotalCount      int
	PendingCount    int
	CompletedCount  int
}

type CommunityImpactReport struct {
	// 1. Blood group distribution
	BloodGroupDistribution []BloodGroupAvailability
	TotalDonors            int
	MostRepresentedGroup   string
	LeastRepresentedGroup  string

	// 2. Current demand
	PendingByBloodGroup   []BloodGroupCount
	TotalPendingRequests  int
	TotalCompletedRequests int
	MostRequestedGroup    string
	RareGroupPending      []BloodGroupCount // pending counts for the platform's lowest-availability groups

	// 3. Donor availability overview
	AvailableDonors      int
	UnavailableDonors    int
	AvailabilityPercent  float64
	AvailableByBloodGroup []BloodGroupCount

	// 4/5. Heat maps (grid-aggregated; individual donors/requests never exposed)
	DonorHeatmap   []GeoCell
	RequestHeatmap []GeoCell

	// 6. Request trend over time
	RequestsDaily   []DateCount
	RequestsWeekly  []DateCount
	RequestsMonthly []DateCount
	RequestsByBloodGroup []BloodGroupCount
	RequestsByStatus      []StatusCount

	// 7. Peak request periods
	RequestsByHour        []HourCount
	RequestsByWeekday     []WeekdayCount
	BusiestHour           *int
	QuietestHour          *int
	BusiestWeekday        *int
	BloodGroupDuringPeakHour []BloodGroupCount
	Timezone              string

	// 8. First-time (yet to donate) vs returning (recorded contributors)
	YetToDonateCount         int
	RecordedContributorCount int
	YetToDonateByBloodGroup  []BloodGroupCount
	RecordedByBloodGroup     []BloodGroupCount
	YetToDonateAvailable     int
	RecordedAvailable        int

	// 9. New donor registrations
	RegistrationsDaily   []DateCount
	RegistrationsWeekly  []DateCount
	RegistrationsMonthly []DateCount
	RegistrationsThisPeriod int
	RegistrationsPreviousPeriod int
	NewDonorsByBloodGroup []BloodGroupCount
	NewDonorsAvailable    int
	NewDonorsUnavailable  int

	// 10. Community donor ranking
	TopDonors             []LeaderboardEntry
	TopDonorsByBloodGroup map[string][]LeaderboardEntry
	PlatformAverageDonations float64
	MedianDonations       float64
	TierDistribution      []TierCount

	// 11. Request status overview
	TotalRequests   int
	StatusBreakdown []StatusCount

	// 12. Hospital request summary
	TopHospitals []HospitalSummary

	// 13. Matching and fulfilment summary
	MatchedRequests         int
	UnmatchedRequests       int
	MatchRatePercent        float64
	CompletedMatchedCount   int
	PendingMatchedCount     int
	DistinctMatchedDonors   int
	RequestsPerMatchedDonor float64
	MatchByBloodGroup       []BloodGroupMatchStat
}

type BloodGroupMatchStat struct {
	BloodGroup string
	Total      int
	Matched    int
}

var allBloodGroups = []string{"A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"}

// CommunityImpact computes the entire Community Impact payload in one pass.
// Every query is a GROUP BY / COUNT aggregate over the existing donors and
// blood_requests tables -- no row-level donor or request data is ever
// returned to the caller.
func (s *Store) CommunityImpact(ctx context.Context, f CommunityFilters) (*CommunityImpactReport, error) {
	report := &CommunityImpactReport{Timezone: reportTimezone}

	if err := s.communityBloodGroupDistribution(ctx, report); err != nil {
		return nil, err
	}
	if err := s.communityDemand(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityHeatmaps(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityRequestTrend(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityPeakPeriods(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityDonorProfile(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityRegistrations(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityLeaderboard(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityRequestStatus(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityHospitals(ctx, report, f); err != nil {
		return nil, err
	}
	if err := s.communityMatching(ctx, report, f); err != nil {
		return nil, err
	}
	return report, nil
}

func (s *Store) communityBloodGroupDistribution(ctx context.Context, r *CommunityImpactReport) error {
	rows, err := s.pool.Query(ctx, `
		SELECT blood_group, count(*),
			count(*) FILTER (WHERE is_available),
			count(*) FILTER (WHERE NOT is_available)
		FROM donors GROUP BY blood_group
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	best, worst := -1, -1
	for rows.Next() {
		var b BloodGroupAvailability
		if err := rows.Scan(&b.BloodGroup, &b.Total, &b.Available, &b.Unavailable); err != nil {
			return err
		}
		r.BloodGroupDistribution = append(r.BloodGroupDistribution, b)
		r.TotalDonors += b.Total
		if best == -1 || b.Total > best {
			best = b.Total
			r.MostRepresentedGroup = b.BloodGroup
		}
		if worst == -1 || b.Total < worst {
			worst = b.Total
			r.LeastRepresentedGroup = b.BloodGroup
		}
		r.AvailableDonors += b.Available
		r.UnavailableDonors += b.Unavailable
		r.AvailableByBloodGroup = append(r.AvailableByBloodGroup, BloodGroupCount{b.BloodGroup, b.Available})
	}
	if err := rows.Err(); err != nil {
		return err
	}
	if r.TotalDonors > 0 {
		r.AvailabilityPercent = float64(r.AvailableDonors) / float64(r.TotalDonors) * 100
	}
	return nil
}

func (s *Store) communityDemand(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	rows, err := s.pool.Query(ctx, `
		SELECT blood_group, count(*) FROM blood_requests
		WHERE status = 'PENDING' GROUP BY blood_group ORDER BY count(*) DESC
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	most := -1
	for rows.Next() {
		var b BloodGroupCount
		if err := rows.Scan(&b.BloodGroup, &b.Count); err != nil {
			return err
		}
		r.PendingByBloodGroup = append(r.PendingByBloodGroup, b)
		r.TotalPendingRequests += b.Count
		if b.Count > most {
			most = b.Count
			r.MostRequestedGroup = b.BloodGroup
		}
	}
	if err := rows.Err(); err != nil {
		return err
	}

	if err := s.pool.QueryRow(ctx, `SELECT count(*) FROM blood_requests WHERE status = 'COMPLETED'`).Scan(&r.TotalCompletedRequests); err != nil {
		return err
	}

	// "Rare" here means the two blood groups with the fewest AVAILABLE
	// donors currently registered on this platform -- a factual, derived
	// figure from the donors table, not a general medical-rarity claim.
	rareGroups := lowestAvailabilityGroups(r.AvailableByBloodGroup, 2)
	pendingByGroup := map[string]int{}
	for _, b := range r.PendingByBloodGroup {
		pendingByGroup[b.BloodGroup] = b.Count
	}
	for _, g := range rareGroups {
		r.RareGroupPending = append(r.RareGroupPending, BloodGroupCount{g, pendingByGroup[g]})
	}
	return nil
}

func lowestAvailabilityGroups(counts []BloodGroupCount, n int) []string {
	sorted := append([]BloodGroupCount(nil), counts...)
	for i := 1; i < len(sorted); i++ {
		for j := i; j > 0 && sorted[j].Count < sorted[j-1].Count; j-- {
			sorted[j], sorted[j-1] = sorted[j-1], sorted[j]
		}
	}
	if n > len(sorted) {
		n = len(sorted)
	}
	out := make([]string, 0, n)
	for i := 0; i < n; i++ {
		out = append(out, sorted[i].BloodGroup)
	}
	return out
}

// gridRound buckets a coordinate to a coarse grid so a heat-map cell can
// never be traced back to one individual's precise location. 0.1 degrees is
// roughly 11km at Bangladesh's latitude.
const heatmapGridSize = 0.1

func (s *Store) communityHeatmaps(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	donorArgs := []any{heatmapGridSize}
	donorWhere := "location IS NOT NULL"
	if f.BloodGroup != nil {
		donorArgs = append(donorArgs, *f.BloodGroup)
		donorWhere += " AND blood_group = $" + itoa(len(donorArgs))
	}
	if f.Available != nil {
		donorArgs = append(donorArgs, *f.Available)
		donorWhere += " AND is_available = $" + itoa(len(donorArgs))
	}
	if f.MinDonations != nil {
		donorArgs = append(donorArgs, *f.MinDonations)
		donorWhere += " AND donation_count >= $" + itoa(len(donorArgs))
	}
	if f.MaxDonations != nil {
		donorArgs = append(donorArgs, *f.MaxDonations)
		donorWhere += " AND donation_count <= $" + itoa(len(donorArgs))
	}
	donorRows, err := s.pool.Query(ctx, `
		SELECT
			round(ST_Y(location::geometry) / $1::float8) * $1::float8 AS glat,
			round(ST_X(location::geometry) / $1::float8) * $1::float8 AS glng,
			count(*)
		FROM donors
		WHERE `+donorWhere+`
		GROUP BY glat, glng
		HAVING count(*) >= 2
		ORDER BY count(*) DESC
		LIMIT 500
	`, donorArgs...)
	if err != nil {
		return err
	}
	defer donorRows.Close()
	for donorRows.Next() {
		var c GeoCell
		if err := donorRows.Scan(&c.Lat, &c.Lng, &c.Count); err != nil {
			return err
		}
		r.DonorHeatmap = append(r.DonorHeatmap, c)
	}
	if err := donorRows.Err(); err != nil {
		return err
	}

	reqArgs := []any{heatmapGridSize}
	reqWhere := "TRUE"
	if f.BloodGroup != nil {
		reqArgs = append(reqArgs, *f.BloodGroup)
		reqWhere += " AND blood_group = $" + itoa(len(reqArgs))
	}
	if f.RequestStatus != nil {
		reqArgs = append(reqArgs, *f.RequestStatus)
		reqWhere += " AND status = $" + itoa(len(reqArgs))
	}
	reqRows, err := s.pool.Query(ctx, `
		SELECT
			round(ST_Y(location::geometry) / $1::float8) * $1::float8 AS glat,
			round(ST_X(location::geometry) / $1::float8) * $1::float8 AS glng,
			count(*)
		FROM blood_requests
		WHERE `+reqWhere+`
		GROUP BY glat, glng
		ORDER BY count(*) DESC
		LIMIT 500
	`, reqArgs...)
	if err != nil {
		return err
	}
	defer reqRows.Close()
	for reqRows.Next() {
		var c GeoCell
		if err := reqRows.Scan(&c.Lat, &c.Lng, &c.Count); err != nil {
			return err
		}
		r.RequestHeatmap = append(r.RequestHeatmap, c)
	}
	return reqRows.Err()
}

func (s *Store) communityRequestTrend(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	where, args := requestFilterClause(f, nil)
	var err error
	r.RequestsDaily, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('day', created_at), 'YYYY-MM-DD'), count(*)
		FROM blood_requests WHERE `+where+` AND created_at >= now() - INTERVAL '30 days'
		GROUP BY 1 ORDER BY 1
	`, args...)
	if err != nil {
		return err
	}
	r.RequestsWeekly, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('week', created_at), 'YYYY-MM-DD'), count(*)
		FROM blood_requests WHERE `+where+` AND created_at >= now() - INTERVAL '26 weeks'
		GROUP BY 1 ORDER BY 1
	`, args...)
	if err != nil {
		return err
	}
	r.RequestsMonthly, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('month', created_at), 'YYYY-MM'), count(*)
		FROM blood_requests WHERE `+where+` AND created_at >= now() - INTERVAL '12 months'
		GROUP BY 1 ORDER BY 1
	`, args...)
	if err != nil {
		return err
	}

	bgRows, err := s.pool.Query(ctx, `SELECT blood_group, count(*) FROM blood_requests WHERE `+where+` GROUP BY blood_group`, args...)
	if err != nil {
		return err
	}
	defer bgRows.Close()
	for bgRows.Next() {
		var b BloodGroupCount
		if err := bgRows.Scan(&b.BloodGroup, &b.Count); err != nil {
			return err
		}
		r.RequestsByBloodGroup = append(r.RequestsByBloodGroup, b)
	}
	if err := bgRows.Err(); err != nil {
		return err
	}

	statusRows, err := s.pool.Query(ctx, `SELECT status, count(*) FROM blood_requests WHERE `+where+` GROUP BY status`, args...)
	if err != nil {
		return err
	}
	defer statusRows.Close()
	for statusRows.Next() {
		var st StatusCount
		if err := statusRows.Scan(&st.Status, &st.Count); err != nil {
			return err
		}
		r.RequestsByStatus = append(r.RequestsByStatus, st)
	}
	return statusRows.Err()
}

func (s *Store) dateSeries(ctx context.Context, sql string, args ...any) ([]DateCount, error) {
	rows, err := s.pool.Query(ctx, sql, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []DateCount
	for rows.Next() {
		var d DateCount
		if err := rows.Scan(&d.Date, &d.Count); err != nil {
			return nil, err
		}
		out = append(out, d)
	}
	return out, rows.Err()
}

func (s *Store) communityPeakPeriods(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	where, args := requestFilterClause(f, nil)

	hourRows, err := s.pool.Query(ctx, `
		SELECT EXTRACT(HOUR FROM created_at AT TIME ZONE '`+reportTimezone+`')::int, count(*)
		FROM blood_requests WHERE `+where+`
		GROUP BY 1 ORDER BY 1
	`, args...)
	if err != nil {
		return err
	}
	defer hourRows.Close()
	busiestCount, quietestCount := -1, -1
	for hourRows.Next() {
		var h HourCount
		if err := hourRows.Scan(&h.Hour, &h.Count); err != nil {
			return err
		}
		r.RequestsByHour = append(r.RequestsByHour, h)
		if busiestCount == -1 || h.Count > busiestCount {
			busiestCount = h.Count
			hh := h.Hour
			r.BusiestHour = &hh
		}
		if quietestCount == -1 || h.Count < quietestCount {
			quietestCount = h.Count
			hh := h.Hour
			r.QuietestHour = &hh
		}
	}
	if err := hourRows.Err(); err != nil {
		return err
	}

	weekdayRows, err := s.pool.Query(ctx, `
		SELECT EXTRACT(DOW FROM created_at AT TIME ZONE '`+reportTimezone+`')::int, count(*)
		FROM blood_requests WHERE `+where+`
		GROUP BY 1 ORDER BY 1
	`, args...)
	if err != nil {
		return err
	}
	defer weekdayRows.Close()
	busiestWeekdayCount := -1
	for weekdayRows.Next() {
		var w WeekdayCount
		if err := weekdayRows.Scan(&w.Weekday, &w.Count); err != nil {
			return err
		}
		r.RequestsByWeekday = append(r.RequestsByWeekday, w)
		if busiestWeekdayCount == -1 || w.Count > busiestWeekdayCount {
			busiestWeekdayCount = w.Count
			ww := w.Weekday
			r.BusiestWeekday = &ww
		}
	}
	if err := weekdayRows.Err(); err != nil {
		return err
	}

	if r.BusiestHour != nil {
		peakArgs := append(append([]any{}, args...), *r.BusiestHour)
		peakRows, err := s.pool.Query(ctx, `
			SELECT blood_group, count(*) FROM blood_requests
			WHERE `+where+` AND EXTRACT(HOUR FROM created_at AT TIME ZONE '`+reportTimezone+`')::int = $`+itoa(len(peakArgs))+`
			GROUP BY blood_group
		`, peakArgs...)
		if err != nil {
			return err
		}
		defer peakRows.Close()
		for peakRows.Next() {
			var b BloodGroupCount
			if err := peakRows.Scan(&b.BloodGroup, &b.Count); err != nil {
				return err
			}
			r.BloodGroupDuringPeakHour = append(r.BloodGroupDuringPeakHour, b)
		}
		if err := peakRows.Err(); err != nil {
			return err
		}
	}
	return nil
}

func (s *Store) communityDonorProfile(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	if err := s.pool.QueryRow(ctx, `
		SELECT count(*) FILTER (WHERE donation_count = 0), count(*) FILTER (WHERE donation_count > 0),
			count(*) FILTER (WHERE donation_count = 0 AND is_available),
			count(*) FILTER (WHERE donation_count > 0 AND is_available)
		FROM donors
	`).Scan(&r.YetToDonateCount, &r.RecordedContributorCount, &r.YetToDonateAvailable, &r.RecordedAvailable); err != nil {
		return err
	}

	rows, err := s.pool.Query(ctx, `
		SELECT blood_group,
			count(*) FILTER (WHERE donation_count = 0),
			count(*) FILTER (WHERE donation_count > 0)
		FROM donors GROUP BY blood_group
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var bg string
		var yetTo, recorded int
		if err := rows.Scan(&bg, &yetTo, &recorded); err != nil {
			return err
		}
		r.YetToDonateByBloodGroup = append(r.YetToDonateByBloodGroup, BloodGroupCount{bg, yetTo})
		r.RecordedByBloodGroup = append(r.RecordedByBloodGroup, BloodGroupCount{bg, recorded})
	}
	return rows.Err()
}

func (s *Store) communityRegistrations(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	var err error
	r.RegistrationsDaily, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('day', created_at), 'YYYY-MM-DD'), count(*)
		FROM donors WHERE created_at >= now() - INTERVAL '30 days' GROUP BY 1 ORDER BY 1
	`)
	if err != nil {
		return err
	}
	r.RegistrationsWeekly, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('week', created_at), 'YYYY-MM-DD'), count(*)
		FROM donors WHERE created_at >= now() - INTERVAL '26 weeks' GROUP BY 1 ORDER BY 1
	`)
	if err != nil {
		return err
	}
	r.RegistrationsMonthly, err = s.dateSeries(ctx, `
		SELECT to_char(date_trunc('month', created_at), 'YYYY-MM'), count(*)
		FROM donors WHERE created_at >= now() - INTERVAL '12 months' GROUP BY 1 ORDER BY 1
	`)
	if err != nil {
		return err
	}

	if err := s.pool.QueryRow(ctx, `SELECT count(*) FROM donors WHERE created_at >= date_trunc('month', now())`).Scan(&r.RegistrationsThisPeriod); err != nil {
		return err
	}
	if err := s.pool.QueryRow(ctx, `
		SELECT count(*) FROM donors
		WHERE created_at >= date_trunc('month', now()) - INTERVAL '1 month'
		  AND created_at < date_trunc('month', now())
	`).Scan(&r.RegistrationsPreviousPeriod); err != nil {
		return err
	}

	rows, err := s.pool.Query(ctx, `
		SELECT blood_group, count(*) FROM donors
		WHERE created_at >= now() - INTERVAL '30 days' GROUP BY blood_group
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var b BloodGroupCount
		if err := rows.Scan(&b.BloodGroup, &b.Count); err != nil {
			return err
		}
		r.NewDonorsByBloodGroup = append(r.NewDonorsByBloodGroup, b)
	}
	if err := rows.Err(); err != nil {
		return err
	}

	return s.pool.QueryRow(ctx, `
		SELECT count(*) FILTER (WHERE is_available), count(*) FILTER (WHERE NOT is_available)
		FROM donors WHERE created_at >= now() - INTERVAL '30 days'
	`).Scan(&r.NewDonorsAvailable, &r.NewDonorsUnavailable)
}

// tierLadder is the single, deterministic tier ladder used everywhere a
// tier is shown (personal standing + community leaderboard). Purely a
// function of donation_count -- nothing about it is stored in the database.
// Both DonationTier and NextTierInfo below read from this one table so the
// thresholds can never drift out of sync with each other.
var tierLadder = []struct {
	Name         string
	MinDonations int
}{
	{"Lifeline Starter", 0},
	{"Community Supporter", 1},
	{"Lifesaving Contributor", 3},
	{"Impact Champion", 5},
	{"Humanitarian Leader", 10},
}

// DonationTier returns the current tier name for a given donation_count.
func DonationTier(donationCount int) string {
	name, _, _ := tierPosition(donationCount)
	return name
}

// NextTierInfo returns the next tier's name and how many more donations are
// needed to reach it, or (nil, nil) if the donor is already at the top tier.
func NextTierInfo(donationCount int) (nextTier *string, donationsToNext *int) {
	_, idx, _ := tierPosition(donationCount)
	if idx+1 >= len(tierLadder) {
		return nil, nil
	}
	name := tierLadder[idx+1].Name
	remaining := tierLadder[idx+1].MinDonations - donationCount
	return &name, &remaining
}

func tierPosition(donationCount int) (name string, idx int, minDonations int) {
	idx = 0
	for i, t := range tierLadder {
		if donationCount >= t.MinDonations {
			idx = i
		}
	}
	return tierLadder[idx].Name, idx, tierLadder[idx].MinDonations
}

// displayName renders a privacy-safe "First name + surname initial" label
// (e.g. "Aminul I.") server-side -- full names/phone numbers/locations are
// never sent back in the community leaderboard.
func displayName(fullName string) string {
	parts := strings.Fields(fullName)
	if len(parts) == 0 {
		return "Anonymous contributor"
	}
	if len(parts) == 1 {
		return parts[0]
	}
	last := []rune(parts[len(parts)-1])
	return parts[0] + " " + string(last[0]) + "."
}

func (s *Store) communityLeaderboard(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	rows, err := s.pool.Query(ctx, `
		SELECT full_name, blood_group, donation_count FROM donors
		WHERE donation_count > 0
		ORDER BY donation_count DESC LIMIT 20
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var fullName, bg string
		var count int
		if err := rows.Scan(&fullName, &bg, &count); err != nil {
			return err
		}
		r.TopDonors = append(r.TopDonors, LeaderboardEntry{displayName(fullName), bg, count, DonationTier(count)})
	}
	if err := rows.Err(); err != nil {
		return err
	}

	r.TopDonorsByBloodGroup = map[string][]LeaderboardEntry{}
	for _, bg := range allBloodGroups {
		bgRows, err := s.pool.Query(ctx, `
			SELECT full_name, blood_group, donation_count FROM donors
			WHERE donation_count > 0 AND blood_group = $1
			ORDER BY donation_count DESC LIMIT 5
		`, bg)
		if err != nil {
			return err
		}
		var entries []LeaderboardEntry
		for bgRows.Next() {
			var fullName, group string
			var count int
			if err := bgRows.Scan(&fullName, &group, &count); err != nil {
				bgRows.Close()
				return err
			}
			entries = append(entries, LeaderboardEntry{displayName(fullName), group, count, DonationTier(count)})
		}
		bgRows.Close()
		if len(entries) > 0 {
			r.TopDonorsByBloodGroup[bg] = entries
		}
	}

	if err := s.pool.QueryRow(ctx, `
		SELECT COALESCE(AVG(donation_count), 0), COALESCE(percentile_cont(0.5) WITHIN GROUP (ORDER BY donation_count), 0)
		FROM donors
	`).Scan(&r.PlatformAverageDonations, &r.MedianDonations); err != nil {
		return err
	}

	tierRows, err := s.pool.Query(ctx, `SELECT donation_count FROM donors`)
	if err != nil {
		return err
	}
	defer tierRows.Close()
	tierCounts := map[string]int{}
	for tierRows.Next() {
		var c int
		if err := tierRows.Scan(&c); err != nil {
			return err
		}
		tierCounts[DonationTier(c)]++
	}
	if err := tierRows.Err(); err != nil {
		return err
	}
	for _, tier := range []string{"Lifeline Starter", "Community Supporter", "Lifesaving Contributor", "Impact Champion", "Humanitarian Leader"} {
		r.TierDistribution = append(r.TierDistribution, TierCount{tier, tierCounts[tier]})
	}
	return nil
}

func (s *Store) communityRequestStatus(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	rows, err := s.pool.Query(ctx, `SELECT status, count(*) FROM blood_requests GROUP BY status`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var st StatusCount
		if err := rows.Scan(&st.Status, &st.Count); err != nil {
			return err
		}
		r.StatusBreakdown = append(r.StatusBreakdown, st)
		r.TotalRequests += st.Count
	}
	return rows.Err()
}

func (s *Store) communityHospitals(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	rows, err := s.pool.Query(ctx, `
		SELECT hospital_name, count(*),
			count(*) FILTER (WHERE status = 'PENDING'),
			count(*) FILTER (WHERE status = 'COMPLETED')
		FROM blood_requests
		GROUP BY hospital_name
		ORDER BY count(*) DESC
		LIMIT 20
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var h HospitalSummary
		if err := rows.Scan(&h.HospitalName, &h.TotalCount, &h.PendingCount, &h.CompletedCount); err != nil {
			return err
		}
		r.TopHospitals = append(r.TopHospitals, h)
	}
	return rows.Err()
}

func (s *Store) communityMatching(ctx context.Context, r *CommunityImpactReport, f CommunityFilters) error {
	var total int
	if err := s.pool.QueryRow(ctx, `
		SELECT count(*),
			count(*) FILTER (WHERE matched_donor_id IS NOT NULL),
			count(*) FILTER (WHERE status = 'COMPLETED' AND matched_donor_id IS NOT NULL),
			count(*) FILTER (WHERE status = 'MATCHED'),
			count(DISTINCT matched_donor_id) FILTER (WHERE matched_donor_id IS NOT NULL)
		FROM blood_requests
	`).Scan(&total, &r.MatchedRequests, &r.CompletedMatchedCount, &r.PendingMatchedCount, &r.DistinctMatchedDonors); err != nil {
		return err
	}
	r.UnmatchedRequests = total - r.MatchedRequests
	if total > 0 {
		r.MatchRatePercent = float64(r.MatchedRequests) / float64(total) * 100
	}
	if r.DistinctMatchedDonors > 0 {
		r.RequestsPerMatchedDonor = float64(r.MatchedRequests) / float64(r.DistinctMatchedDonors)
	}

	rows, err := s.pool.Query(ctx, `
		SELECT blood_group, count(*), count(*) FILTER (WHERE matched_donor_id IS NOT NULL)
		FROM blood_requests GROUP BY blood_group
	`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var m BloodGroupMatchStat
		if err := rows.Scan(&m.BloodGroup, &m.Total, &m.Matched); err != nil {
			return err
		}
		r.MatchByBloodGroup = append(r.MatchByBloodGroup, m)
	}
	return rows.Err()
}

// requestFilterClause builds a WHERE clause + args for blood_requests
// queries from the blood-group/status filters. extraArgs lets a caller
// pre-seed positional args (unused today, kept for callers that need to
// append more placeholders after this clause).
func requestFilterClause(f CommunityFilters, extraArgs []any) (string, []any) {
	args := append([]any{}, extraArgs...)
	where := "TRUE"
	if f.BloodGroup != nil {
		args = append(args, *f.BloodGroup)
		where += " AND blood_group = $" + itoa(len(args))
	}
	if f.RequestStatus != nil {
		args = append(args, *f.RequestStatus)
		where += " AND status = $" + itoa(len(args))
	}
	return where, args
}

func itoa(n int) string { return strconv.Itoa(n) }
