package com.roktobondhu.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roktobondhu.app.model.CommunityImpactReport
import com.roktobondhu.app.ui.theme.BloodRed
import com.roktobondhu.app.ui.theme.DeepGreen
import com.roktobondhu.app.ui.theme.Ink

/**
 * "Community Impact" -- the 13 platform-wide reports from the Impact &
 * Insights spec. Every number here comes straight from
 * GET /api/v1/reports/community; this screen only lays it out.
 *
 * Filters map 1:1 to what backend/internal/store/reports.go's
 * CommunityFilters actually supports (blood group, availability, request
 * status) -- date range and geographic-area filters are intentionally left
 * out since the community endpoint doesn't accept them, per the spec's
 * "never a filter unsupportable by current data" rule.
 */
data class CommunityFilterState(
    val bloodGroup: String? = null,
    val available: Boolean? = null,
    val status: String? = null
)

sealed class CommunityImpactUiState {
    object Loading : CommunityImpactUiState()
    data class Error(val message: String) : CommunityImpactUiState()
    data class Loaded(val report: CommunityImpactReport) : CommunityImpactUiState()
}

private val bloodGroups = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")
private val requestStatuses = listOf("PENDING", "MATCHED", "COMPLETED", "EXPIRED", "CANCELLED")
private val chartPalette = listOf(BloodRed, DeepGreen, Color(0xFFE8A33D), Color(0xFF3D7DE8), Color(0xFF9B59B6), Color(0xFF17A2A2))

@Composable
fun CommunityImpactScreen(
    state: CommunityImpactUiState,
    filters: CommunityFilterState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onFiltersChanged: (CommunityFilterState) -> Unit
) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFFFFFEFA), Color(0xFFF4FBF1), Color(0xFFE4F3DF)), Offset.Zero, Offset(1000f, 1800f))
        )
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ReportHeader(
                title = "Community Impact",
                subtitle = "How the whole donor community is showing up together.",
                onBack = onBack,
                onRefresh = onRefresh,
                isRefreshing = state is CommunityImpactUiState.Loading
            )

            FilterBar(filters, onFiltersChanged)

            when (state) {
                is CommunityImpactUiState.Loading -> LoadingState()
                is CommunityImpactUiState.Error -> ErrorState(state.message, onRefresh)
                is CommunityImpactUiState.Loaded -> CommunityImpactContent(state.report)
            }
        }
    }
}

@Composable
private fun FilterBar(filters: CommunityFilterState, onChanged: (CommunityFilterState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScrollRow(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip("All groups", filters.bloodGroup == null) { onChanged(filters.copy(bloodGroup = null)) }
            bloodGroups.forEach { bg ->
                FilterChip(bg, filters.bloodGroup == bg) { onChanged(filters.copy(bloodGroup = if (filters.bloodGroup == bg) null else bg)) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScrollRow(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip("Any availability", filters.available == null) { onChanged(filters.copy(available = null)) }
            FilterChip("Available", filters.available == true) { onChanged(filters.copy(available = if (filters.available == true) null else true)) }
            FilterChip("Unavailable", filters.available == false) { onChanged(filters.copy(available = if (filters.available == false) null else false)) }
        }
        Row(Modifier.fillMaxWidth().horizontalScrollRow(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip("All statuses", filters.status == null) { onChanged(filters.copy(status = null)) }
            requestStatuses.forEach { st ->
                FilterChip(st, filters.status == st) { onChanged(filters.copy(status = if (filters.status == st) null else st)) }
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollRow(): Modifier = this.then(
    Modifier.horizontalScroll(rememberScrollState())
)

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = if (selected) Color.White else Ink.copy(.68f),
        modifier = Modifier
            .background(if (selected) DeepGreen else Color.White.copy(.7f), RoundedCornerShape(20.dp))
            .border(1.dp, if (selected) DeepGreen else Color.White, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun CommunityImpactContent(report: CommunityImpactReport) {
    BloodGroupDistributionSection(report)
    DemandSection(report)
    AvailabilitySection(report)
    DonorHeatmapSection(report)
    RequestHeatmapSection(report)
    RequestTrendSection(report)
    PeakPeriodsSection(report)
    DonorProfileSection(report)
    NewRegistrationsSection(report)
    LeaderboardSection(report)
    RequestStatusSection(report)
    HospitalsSection(report)
    MatchingSection(report)
}

// 1. Blood group distribution
@Composable
private fun BloodGroupDistributionSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Blood Group Distribution", trailing = "${report.totalDonors} donors")
        if (report.bloodGroupDistribution.isEmpty()) {
            EmptyState("No donors registered yet", "Once donors register, their blood-group distribution will appear here.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.bloodGroupDistribution.map { it.bloodGroup to it.total }, tint = BloodRed, maxRows = 8)
            }
            NoteStrip("Most represented: ${report.mostRepresentedGroup.ifBlank { "n/a" }}. Least represented: ${report.leastRepresentedGroup.ifBlank { "n/a" }}.")
        }
    }
}

// 2. Current blood demand
@Composable
private fun DemandSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Current Blood Demand")
        KpiRow(
            listOf(
                Triple("Pending requests", "${report.demand.totalPending}", BloodRed),
                Triple("Completed requests", "${report.demand.totalCompleted}", DeepGreen),
                Triple("Most requested", report.demand.mostRequestedGroup.ifBlank { "—" }, Ink)
            )
        )
        if (report.demand.pendingByBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.demand.pendingByBloodGroup.map { it.bloodGroup to it.count }, tint = BloodRed)
            }
        }
        if (report.demand.rareGroupPending.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Lower-availability groups, pending requests", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.demand.rareGroupPending.map { it.bloodGroup to it.count }, tint = Color(0xFFE8A33D))
            }
        }
        NoteStrip(report.demand.note)
    }
}

// 3. Donor availability overview
@Composable
private fun AvailabilitySection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Donor Availability Overview")
        KpiRow(
            listOf(
                Triple("Available", "${report.availability.available}", DeepGreen),
                Triple("Unavailable", "${report.availability.unavailable}", BloodRed),
                Triple("Availability", "${report.availability.availabilityPercent.oneDecimal()}%", Ink)
            )
        )
        if (report.availability.availableByBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.availability.availableByBloodGroup.map { it.bloodGroup to it.count }, tint = DeepGreen)
            }
        }
    }
}

// 4. Active donor heat map
@Composable
private fun DonorHeatmapSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Active Donor Heat Map")
        if (report.donorHeatmap.isEmpty()) {
            EmptyState("Not enough clustered donor data yet", "Donor location clusters will appear here once enough donors share a nearby area.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                HeatGrid(report.donorHeatmap.map { Triple(it.lat, it.lng, it.count) }, tint = DeepGreen)
            }
        }
        NoteStrip(report.heatmapNote)
    }
}

// 5. Blood-request heat map
@Composable
private fun RequestHeatmapSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Request Concentration Map")
        if (report.requestHeatmap.isEmpty()) {
            EmptyState("No request concentration yet", "High-demand areas will appear here as blood requests are created.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                HeatGrid(report.requestHeatmap.map { Triple(it.lat, it.lng, it.count) }, tint = BloodRed)
            }
            NoteStrip("Cells reflect request concentration / active request zones grouped by area -- not a verified emergency rate.")
        }
    }
}

// 6. Request trend over time
@Composable
private fun RequestTrendSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Request Trend Over Time")
        if (report.requestTrend.daily.isEmpty()) {
            EmptyState("Not enough request history yet", "Daily request volume will appear here as requests come in.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Daily requests, last 30 days", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                TrendSparkline(report.requestTrend.daily.map { it.count }, report.requestTrend.daily.map { it.date }, tint = BloodRed)
            }
        }
        if (report.requestTrend.byBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("By blood group", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.requestTrend.byBloodGroup.map { it.bloodGroup to it.count }, tint = BloodRed)
            }
        }
        if (report.requestTrend.byStatus.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Completed vs pending vs other", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(8.dp))
                DonutChart(report.requestTrend.byStatus.map { it.status to it.count }, chartPalette, centerLabel = "Requests")
            }
        }
    }
}

// 7. Peak request periods
@Composable
private fun PeakPeriodsSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Peak Request Periods", trailing = report.peakPeriods.timezone)
        KpiRow(
            listOf(
                Triple("Busiest hour", report.peakPeriods.busiestHour?.let { "${it}:00" } ?: "—", BloodRed),
                Triple("Quietest hour", report.peakPeriods.quietestHour?.let { "${it}:00" } ?: "—", DeepGreen),
                Triple("Busiest weekday", report.peakPeriods.busiestWeekday?.let { weekdayName(it) } ?: "—", Ink)
            )
        )
        if (report.peakPeriods.byHour.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Requests by hour of day", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.peakPeriods.byHour.map { "${it.hour}:00" to it.count }, tint = BloodRed, maxRows = 24)
            }
        }
        if (report.peakPeriods.byWeekday.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Requests by weekday", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.peakPeriods.byWeekday.map { weekdayName(it.weekday) to it.count }, tint = DeepGreen)
            }
        }
        if (report.peakPeriods.bloodGroupDuringPeakHour.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Blood-group demand during peak hour", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.peakPeriods.bloodGroupDuringPeakHour.map { it.bloodGroup to it.count }, tint = Color(0xFFE8A33D))
            }
        }
    }
}

private fun weekdayName(dow: Int): String = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").getOrElse(dow) { "?" }

// 8. First-time vs returning donor profile
@Composable
private fun DonorProfileSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Yet-to-Donate vs Recorded Contributors")
        KpiRow(
            listOf(
                Triple("Yet to donate", "${report.donorProfile.yetToDonateCount}", Ink),
                Triple("Recorded contributors", "${report.donorProfile.recordedContributorCount}", DeepGreen),
                Triple("Available (recorded)", "${report.donorProfile.recordedAvailable}", DeepGreen)
            )
        )
        if (report.donorProfile.recordedByBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Recorded contributors by blood group", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.donorProfile.recordedByBloodGroup.map { it.bloodGroup to it.count }, tint = DeepGreen)
            }
        }
        NoteStrip("\"Recorded contributors\" means donors with donation_count greater than zero on this platform -- \"Yet to donate\" donors haven't logged a donation yet, which isn't the same as being a first-time donor in real life.")
    }
}

// 9. New donor registrations
@Composable
private fun NewRegistrationsSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("New Donor Registrations")
        KpiRow(
            listOf(
                Triple("This month", "${report.newRegistrations.thisPeriod}", DeepGreen),
                Triple("Previous month", "${report.newRegistrations.previousPeriod}", Ink),
                Triple("Available", "${report.newRegistrations.available}", DeepGreen)
            )
        )
        if (report.newRegistrations.daily.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Daily registrations, last 30 days", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                TrendSparkline(report.newRegistrations.daily.map { it.count }, report.newRegistrations.daily.map { it.date }, tint = DeepGreen)
            }
        }
        if (report.newRegistrations.byBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.newRegistrations.byBloodGroup.map { it.bloodGroup to it.count }, tint = BloodRed)
            }
        }
    }
}

// 10. Community donor ranking
@Composable
private fun LeaderboardSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Community Donor Ranking")
        KpiRow(
            listOf(
                Triple("Platform average", report.leaderboard.platformAverageDonations.oneDecimal(), Ink),
                Triple("Median donations", report.leaderboard.medianDonations.oneDecimal(), DeepGreen)
            )
        )
        if (report.leaderboard.top.isEmpty()) {
            EmptyState("No ranked donors yet", "Once donors record donations, the community leaderboard will appear here.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.leaderboard.top.take(10).forEachIndexed { i, entry ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("#${i + 1}", fontWeight = FontWeight.Black, fontSize = 13.sp, color = if (i < 3) BloodRed else Ink.copy(.55f), modifier = Modifier.width(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.displayName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${entry.bloodGroup} • ${entry.tier}", fontSize = 11.sp, color = Ink.copy(.55f))
                            }
                            Text("${entry.donationCount}", fontWeight = FontWeight.Black, fontSize = 14.sp, color = DeepGreen)
                        }
                    }
                }
            }
        }
        if (report.leaderboard.tierDistribution.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Tier distribution", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(8.dp))
                DonutChart(report.leaderboard.tierDistribution.map { it.tier to it.count }, chartPalette, centerLabel = "Donors")
            }
        }
        NoteStrip(report.leaderboard.privacyNote)
    }
}

// 11. Request status overview
@Composable
private fun RequestStatusSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Request Status Overview", trailing = "${report.requestStatus.total} total")
        if (report.requestStatus.byStatus.isEmpty()) {
            EmptyState("No requests recorded yet", "Request status breakdowns will appear here once requests are created.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                DonutChart(report.requestStatus.byStatus.map { it.status to it.count }, chartPalette, centerLabel = "Requests")
            }
        }
    }
}

// 12. Hospital request summary
@Composable
private fun HospitalsSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Hospital Request Summary", trailing = if (report.hospitals.top.isNotEmpty()) "${report.hospitals.top.size} hospitals" else null)
        if (report.hospitals.top.isEmpty()) {
            EmptyState("No hospital activity yet", "Hospital-level request activity will appear here once requests are created.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.hospitals.top.map { it.hospitalName.ifBlank { "Unspecified hospital" } to it.totalCount }, tint = BloodRed, maxRows = 10)
            }
        }
        NoteStrip(report.hospitals.note)
    }
}

// 13. Basic matching and fulfilment summary
@Composable
private fun MatchingSection(report: CommunityImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Matching & Fulfilment Summary")
        KpiRow(
            listOf(
                Triple("Match rate", "${report.matching.matchRatePercent.oneDecimal()}%", DeepGreen),
                Triple("Matched", "${report.matching.matchedRequests}", DeepGreen),
                Triple("Unmatched", "${report.matching.unmatchedRequests}", BloodRed)
            )
        )
        KpiRow(
            listOf(
                Triple("Completed (matched)", "${report.matching.completedMatchedCount}", DeepGreen),
                Triple("Pending (matched)", "${report.matching.pendingMatchedCount}", Ink),
                Triple("Requests / matched donor", report.matching.requestsPerMatchedDonor.oneDecimal(), Ink)
            )
        )
        if (report.matching.byBloodGroup.isNotEmpty()) {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Match rate by blood group", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                BarChart(report.matching.byBloodGroup.map { it.bloodGroup to it.matched }, tint = DeepGreen)
            }
        }
        NoteStrip(report.matching.note)
    }
}
