package com.roktobondhu.app.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Models for the "Impact & Insights" reporting module. Kept in a separate
 * file from Models.kt (same package, same fromJson-companion convention)
 * so this additive feature never touches a file other parties may be
 * editing concurrently.
 *
 * These mirror the JSON shapes produced by
 * backend/internal/api/report_handlers.go exactly -- field names below use
 * the same snake_case-to-camelCase mapping as every other model in this file.
 */

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (has(key) && !isNull(key)) getInt(key) else null

private fun jsonArrayOf(o: JSONObject, key: String): JSONArray =
    if (o.has(key) && !o.isNull(key)) o.getJSONArray(key) else JSONArray()

data class MonthCount(val month: String, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = MonthCount(o.optString("month", ""), o.optInt("count", 0))
    }
}

data class BloodGroupCount(val bloodGroup: String, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = BloodGroupCount(o.optString("blood_group", ""), o.optInt("count", 0))
    }
}

data class BloodGroupAvailability(
    val bloodGroup: String,
    val total: Int,
    val percentOfDonors: Double,
    val available: Int,
    val unavailable: Int
) {
    companion object {
        fun fromJson(o: JSONObject) = BloodGroupAvailability(
            bloodGroup = o.optString("blood_group", ""),
            total = o.optInt("total", 0),
            percentOfDonors = o.optDouble("percent_of_donors", 0.0),
            available = o.optInt("available", 0),
            unavailable = o.optInt("unavailable", 0)
        )
    }
}

data class GeoCell(val lat: Double, val lng: Double, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = GeoCell(o.optDouble("lat", 0.0), o.optDouble("lng", 0.0), o.optInt("count", 0))
    }
}

data class DateCount(val date: String, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = DateCount(o.optString("date", ""), o.optInt("count", 0))
    }
}

data class HourCount(val hour: Int, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = HourCount(o.optInt("hour", 0), o.optInt("count", 0))
    }
}

data class WeekdayCount(val weekday: Int, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = WeekdayCount(o.optInt("weekday", 0), o.optInt("count", 0))
    }
}

data class StatusCount(val status: String, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = StatusCount(o.optString("status", ""), o.optInt("count", 0))
    }
}

data class LeaderboardEntry(
    val displayName: String,
    val bloodGroup: String,
    val donationCount: Int,
    val tier: String
) {
    companion object {
        fun fromJson(o: JSONObject) = LeaderboardEntry(
            displayName = o.optString("display_name", "Anonymous contributor"),
            bloodGroup = o.optString("blood_group", ""),
            donationCount = o.optInt("donation_count", 0),
            tier = o.optString("tier", "")
        )
    }
}

data class TierCount(val tier: String, val count: Int) {
    companion object {
        fun fromJson(o: JSONObject) = TierCount(o.optString("tier", ""), o.optInt("count", 0))
    }
}

data class HospitalSummary(
    val hospitalName: String,
    val totalCount: Int,
    val pendingCount: Int,
    val completedCount: Int
) {
    companion object {
        fun fromJson(o: JSONObject) = HospitalSummary(
            hospitalName = o.optString("hospital_name", ""),
            totalCount = o.optInt("total_count", 0),
            pendingCount = o.optInt("pending_count", 0),
            completedCount = o.optInt("completed_count", 0)
        )
    }
}

data class BloodGroupMatchStat(
    val bloodGroup: String,
    val total: Int,
    val matched: Int,
    val matchPercent: Double
) {
    companion object {
        fun fromJson(o: JSONObject) = BloodGroupMatchStat(
            bloodGroup = o.optString("blood_group", ""),
            total = o.optInt("total", 0),
            matched = o.optInt("matched", 0),
            matchPercent = o.optDouble("match_percent", 0.0)
        )
    }
}

// --- My Impact ---------------------------------------------------------

data class MyImpactDonorSummary(
    val bloodGroup: String,
    val isAvailable: Boolean,
    val donationCount: Int,
    val lastDonatedAt: String?,
    val daysSinceLastDonation: Int?,
    val cooldownDaysRemaining: Int,
    val registeredAt: String
)

data class MyImpactStanding(
    val overallRank: Int,
    val totalDonors: Int,
    val overallPercentile: Double,
    val bloodGroupRank: Int,
    val bloodGroupTotalDonors: Int,
    val bloodGroupPercentile: Double,
    val platformAverageDonations: Double,
    val tier: String,
    val nextTier: String?,
    val donationsToNextTier: Int?
)

data class MyImpactActivity(
    val matchedRequestCount: Int,
    val completedRequestCount: Int,
    val pendingMatchedCount: Int,
    val mostRecentMatchedRequestAt: String?,
    val topHospital: String?
)

data class HospitalContribution(val hospitalName: String, val matchedCount: Int, val completedCount: Int) {
    companion object {
        fun fromJson(o: JSONObject) = HospitalContribution(
            hospitalName = o.optString("hospital_name", ""),
            matchedCount = o.optInt("matched_count", 0),
            completedCount = o.optInt("completed_count", 0)
        )
    }
}

data class MyImpactTrend(
    val lastDonationMilestone: String?,
    val monthlyMatchedRequests: List<MonthCount>,
    val monthlyCompletedRequests: List<MonthCount>
)

data class MyImpactReport(
    val donor: MyImpactDonorSummary,
    val standing: MyImpactStanding,
    val activity: MyImpactActivity,
    val hospitals: List<HospitalContribution>,
    val trend: MyImpactTrend,
    val notes: Map<String, String>
) {
    companion object {
        fun fromJson(o: JSONObject): MyImpactReport {
            val d = o.getJSONObject("donor")
            val donor = MyImpactDonorSummary(
                bloodGroup = d.optString("blood_group", ""),
                isAvailable = d.optBoolean("is_available", false),
                donationCount = d.optInt("donation_count", 0),
                lastDonatedAt = d.optStringOrNull("last_donated_at"),
                daysSinceLastDonation = d.optIntOrNull("days_since_last_donation"),
                cooldownDaysRemaining = d.optInt("cooldown_days_remaining", 0),
                registeredAt = d.optString("registered_at", "")
            )

            val st = o.getJSONObject("standing")
            val standing = MyImpactStanding(
                overallRank = st.optInt("overall_rank", 0),
                totalDonors = st.optInt("total_donors", 0),
                overallPercentile = st.optDouble("overall_percentile", 0.0),
                bloodGroupRank = st.optInt("blood_group_rank", 0),
                bloodGroupTotalDonors = st.optInt("blood_group_total_donors", 0),
                bloodGroupPercentile = st.optDouble("blood_group_percentile", 0.0),
                platformAverageDonations = st.optDouble("platform_average_donations", 0.0),
                tier = st.optString("tier", "Lifeline Starter"),
                nextTier = st.optStringOrNull("next_tier"),
                donationsToNextTier = st.optIntOrNull("donations_to_next_tier")
            )

            val act = o.getJSONObject("activity")
            val activity = MyImpactActivity(
                matchedRequestCount = act.optInt("matched_request_count", 0),
                completedRequestCount = act.optInt("completed_request_count", 0),
                pendingMatchedCount = act.optInt("pending_matched_count", 0),
                mostRecentMatchedRequestAt = act.optStringOrNull("most_recent_matched_request_at"),
                topHospital = act.optStringOrNull("top_hospital")
            )

            val hospitalsArr = jsonArrayOf(o, "hospitals")
            val hospitals = (0 until hospitalsArr.length()).map { HospitalContribution.fromJson(hospitalsArr.getJSONObject(it)) }

            val tr = o.getJSONObject("trend")
            val trend = MyImpactTrend(
                lastDonationMilestone = tr.optStringOrNull("last_donation_milestone"),
                monthlyMatchedRequests = jsonArrayOf(tr, "monthly_matched_requests").let { arr -> (0 until arr.length()).map { MonthCount.fromJson(arr.getJSONObject(it)) } },
                monthlyCompletedRequests = jsonArrayOf(tr, "monthly_completed_requests").let { arr -> (0 until arr.length()).map { MonthCount.fromJson(arr.getJSONObject(it)) } }
            )

            val notesObj = if (o.has("notes") && !o.isNull("notes")) o.getJSONObject("notes") else JSONObject()
            val notes = mutableMapOf<String, String>()
            notesObj.keys().forEach { key -> notes[key] = notesObj.optString(key, "") }

            return MyImpactReport(donor, standing, activity, hospitals, trend, notes)
        }
    }
}

// --- Community Impact ----------------------------------------------------

data class CommunityDemand(
    val pendingByBloodGroup: List<BloodGroupCount>,
    val totalPending: Int,
    val totalCompleted: Int,
    val mostRequestedGroup: String,
    val rareGroupPending: List<BloodGroupCount>,
    val note: String
)

data class CommunityAvailability(
    val totalDonors: Int,
    val available: Int,
    val unavailable: Int,
    val availabilityPercent: Double,
    val availableByBloodGroup: List<BloodGroupCount>
)

data class CommunityRequestTrend(
    val daily: List<DateCount>,
    val weekly: List<DateCount>,
    val monthly: List<DateCount>,
    val byBloodGroup: List<BloodGroupCount>,
    val byStatus: List<StatusCount>
)

data class CommunityPeakPeriods(
    val byHour: List<HourCount>,
    val byWeekday: List<WeekdayCount>,
    val busiestHour: Int?,
    val quietestHour: Int?,
    val busiestWeekday: Int?,
    val bloodGroupDuringPeakHour: List<BloodGroupCount>,
    val timezone: String
)

data class CommunityDonorProfile(
    val yetToDonateCount: Int,
    val recordedContributorCount: Int,
    val yetToDonateByBloodGroup: List<BloodGroupCount>,
    val recordedByBloodGroup: List<BloodGroupCount>,
    val yetToDonateAvailable: Int,
    val recordedAvailable: Int
)

data class CommunityNewRegistrations(
    val daily: List<DateCount>,
    val weekly: List<DateCount>,
    val monthly: List<DateCount>,
    val thisPeriod: Int,
    val previousPeriod: Int,
    val byBloodGroup: List<BloodGroupCount>,
    val available: Int,
    val unavailable: Int
)

data class CommunityLeaderboard(
    val top: List<LeaderboardEntry>,
    val topByBloodGroup: Map<String, List<LeaderboardEntry>>,
    val platformAverageDonations: Double,
    val medianDonations: Double,
    val tierDistribution: List<TierCount>,
    val privacyNote: String
)

data class CommunityRequestStatus(val total: Int, val byStatus: List<StatusCount>)

data class CommunityHospitals(val top: List<HospitalSummary>, val note: String)

data class CommunityMatching(
    val totalRequests: Int,
    val matchedRequests: Int,
    val unmatchedRequests: Int,
    val matchRatePercent: Double,
    val completedMatchedCount: Int,
    val pendingMatchedCount: Int,
    val distinctMatchedDonors: Int,
    val requestsPerMatchedDonor: Double,
    val byBloodGroup: List<BloodGroupMatchStat>,
    val note: String
)

data class CommunityImpactReport(
    val bloodGroupDistribution: List<BloodGroupAvailability>,
    val totalDonors: Int,
    val mostRepresentedGroup: String,
    val leastRepresentedGroup: String,
    val demand: CommunityDemand,
    val availability: CommunityAvailability,
    val donorHeatmap: List<GeoCell>,
    val requestHeatmap: List<GeoCell>,
    val heatmapNote: String,
    val requestTrend: CommunityRequestTrend,
    val peakPeriods: CommunityPeakPeriods,
    val donorProfile: CommunityDonorProfile,
    val newRegistrations: CommunityNewRegistrations,
    val leaderboard: CommunityLeaderboard,
    val requestStatus: CommunityRequestStatus,
    val hospitals: CommunityHospitals,
    val matching: CommunityMatching
) {
    companion object {
        fun fromJson(o: JSONObject): CommunityImpactReport {
            fun bgCounts(parent: JSONObject, key: String) =
                jsonArrayOf(parent, key).let { arr -> (0 until arr.length()).map { BloodGroupCount.fromJson(arr.getJSONObject(it)) } }
            fun dateCounts(parent: JSONObject, key: String) =
                jsonArrayOf(parent, key).let { arr -> (0 until arr.length()).map { DateCount.fromJson(arr.getJSONObject(it)) } }

            val distributionArr = jsonArrayOf(o, "blood_group_distribution")
            val distribution = (0 until distributionArr.length()).map { BloodGroupAvailability.fromJson(distributionArr.getJSONObject(it)) }

            val demandObj = o.getJSONObject("demand")
            val demand = CommunityDemand(
                pendingByBloodGroup = bgCounts(demandObj, "pending_by_blood_group"),
                totalPending = demandObj.optInt("total_pending", 0),
                totalCompleted = demandObj.optInt("total_completed", 0),
                mostRequestedGroup = demandObj.optString("most_requested_group", ""),
                rareGroupPending = bgCounts(demandObj, "rare_group_pending"),
                note = demandObj.optString("note", "")
            )

            val availObj = o.getJSONObject("availability")
            val availability = CommunityAvailability(
                totalDonors = availObj.optInt("total_donors", 0),
                available = availObj.optInt("available", 0),
                unavailable = availObj.optInt("unavailable", 0),
                availabilityPercent = availObj.optDouble("availability_percent", 0.0),
                availableByBloodGroup = bgCounts(availObj, "available_by_blood_group")
            )

            val donorHeatmapArr = jsonArrayOf(o, "donor_heatmap")
            val donorHeatmap = (0 until donorHeatmapArr.length()).map { GeoCell.fromJson(donorHeatmapArr.getJSONObject(it)) }
            val requestHeatmapArr = jsonArrayOf(o, "request_heatmap")
            val requestHeatmap = (0 until requestHeatmapArr.length()).map { GeoCell.fromJson(requestHeatmapArr.getJSONObject(it)) }

            val trendObj = o.getJSONObject("request_trend")
            val statusCounts = { parent: JSONObject, key: String ->
                jsonArrayOf(parent, key).let { arr -> (0 until arr.length()).map { StatusCount.fromJson(arr.getJSONObject(it)) } }
            }
            val requestTrend = CommunityRequestTrend(
                daily = dateCounts(trendObj, "daily"),
                weekly = dateCounts(trendObj, "weekly"),
                monthly = dateCounts(trendObj, "monthly"),
                byBloodGroup = bgCounts(trendObj, "by_blood_group"),
                byStatus = statusCounts(trendObj, "by_status")
            )

            val peakObj = o.getJSONObject("peak_periods")
            val hourArr = jsonArrayOf(peakObj, "by_hour")
            val weekdayArr = jsonArrayOf(peakObj, "by_weekday")
            val peakPeriods = CommunityPeakPeriods(
                byHour = (0 until hourArr.length()).map { HourCount.fromJson(hourArr.getJSONObject(it)) },
                byWeekday = (0 until weekdayArr.length()).map { WeekdayCount.fromJson(weekdayArr.getJSONObject(it)) },
                busiestHour = peakObj.optIntOrNull("busiest_hour"),
                quietestHour = peakObj.optIntOrNull("quietest_hour"),
                busiestWeekday = peakObj.optIntOrNull("busiest_weekday"),
                bloodGroupDuringPeakHour = bgCounts(peakObj, "blood_group_during_peak_hour"),
                timezone = peakObj.optString("timezone", "")
            )

            val profileObj = o.getJSONObject("donor_profile")
            val donorProfile = CommunityDonorProfile(
                yetToDonateCount = profileObj.optInt("yet_to_donate_count", 0),
                recordedContributorCount = profileObj.optInt("recorded_contributor_count", 0),
                yetToDonateByBloodGroup = bgCounts(profileObj, "yet_to_donate_by_blood_group"),
                recordedByBloodGroup = bgCounts(profileObj, "recorded_by_blood_group"),
                yetToDonateAvailable = profileObj.optInt("yet_to_donate_available", 0),
                recordedAvailable = profileObj.optInt("recorded_available", 0)
            )

            val regObj = o.getJSONObject("new_registrations")
            val newRegistrations = CommunityNewRegistrations(
                daily = dateCounts(regObj, "daily"),
                weekly = dateCounts(regObj, "weekly"),
                monthly = dateCounts(regObj, "monthly"),
                thisPeriod = regObj.optInt("this_period", 0),
                previousPeriod = regObj.optInt("previous_period", 0),
                byBloodGroup = bgCounts(regObj, "by_blood_group"),
                available = regObj.optInt("available", 0),
                unavailable = regObj.optInt("unavailable", 0)
            )

            val lbObj = o.getJSONObject("leaderboard")
            val topArr = jsonArrayOf(lbObj, "top")
            val top = (0 until topArr.length()).map { LeaderboardEntry.fromJson(topArr.getJSONObject(it)) }
            val topByGroupObj = if (lbObj.has("top_by_blood_group") && !lbObj.isNull("top_by_blood_group")) lbObj.getJSONObject("top_by_blood_group") else JSONObject()
            val topByBloodGroup = mutableMapOf<String, List<LeaderboardEntry>>()
            topByGroupObj.keys().forEach { bg ->
                val arr = topByGroupObj.getJSONArray(bg)
                topByBloodGroup[bg] = (0 until arr.length()).map { LeaderboardEntry.fromJson(arr.getJSONObject(it)) }
            }
            val tierArr = jsonArrayOf(lbObj, "tier_distribution")
            val leaderboard = CommunityLeaderboard(
                top = top,
                topByBloodGroup = topByBloodGroup,
                platformAverageDonations = lbObj.optDouble("platform_average_donations", 0.0),
                medianDonations = lbObj.optDouble("median_donations", 0.0),
                tierDistribution = (0 until tierArr.length()).map { TierCount.fromJson(tierArr.getJSONObject(it)) },
                privacyNote = lbObj.optString("privacy_note", "")
            )

            val statusObj = o.getJSONObject("request_status")
            val requestStatus = CommunityRequestStatus(
                total = statusObj.optInt("total", 0),
                byStatus = statusCounts(statusObj, "by_status")
            )

            val hospObj = o.getJSONObject("hospitals")
            val hospTopArr = jsonArrayOf(hospObj, "top")
            val hospitals = CommunityHospitals(
                top = (0 until hospTopArr.length()).map { HospitalSummary.fromJson(hospTopArr.getJSONObject(it)) },
                note = hospObj.optString("note", "")
            )

            val matchObj = o.getJSONObject("matching")
            val matchByGroupArr = jsonArrayOf(matchObj, "by_blood_group")
            val matching = CommunityMatching(
                totalRequests = matchObj.optInt("total_requests", 0),
                matchedRequests = matchObj.optInt("matched_requests", 0),
                unmatchedRequests = matchObj.optInt("unmatched_requests", 0),
                matchRatePercent = matchObj.optDouble("match_rate_percent", 0.0),
                completedMatchedCount = matchObj.optInt("completed_matched_count", 0),
                pendingMatchedCount = matchObj.optInt("pending_matched_count", 0),
                distinctMatchedDonors = matchObj.optInt("distinct_matched_donors", 0),
                requestsPerMatchedDonor = matchObj.optDouble("requests_per_matched_donor", 0.0),
                byBloodGroup = (0 until matchByGroupArr.length()).map { BloodGroupMatchStat.fromJson(matchByGroupArr.getJSONObject(it)) },
                note = matchObj.optString("note", "")
            )

            return CommunityImpactReport(
                bloodGroupDistribution = distribution,
                totalDonors = o.optInt("total_donors", 0),
                mostRepresentedGroup = o.optString("most_represented_group", ""),
                leastRepresentedGroup = o.optString("least_represented_group", ""),
                demand = demand,
                availability = availability,
                donorHeatmap = donorHeatmap,
                requestHeatmap = requestHeatmap,
                heatmapNote = o.optString("heatmap_note", ""),
                requestTrend = requestTrend,
                peakPeriods = peakPeriods,
                donorProfile = donorProfile,
                newRegistrations = newRegistrations,
                leaderboard = leaderboard,
                requestStatus = requestStatus,
                hospitals = hospitals,
                matching = matching
            )
        }
    }
}
