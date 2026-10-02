package com.roktobondhu.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roktobondhu.app.model.MyImpactReport
import com.roktobondhu.app.ui.theme.BloodRed
import com.roktobondhu.app.ui.theme.DeepGreen
import com.roktobondhu.app.ui.theme.Ink
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * "My Impact" -- the 5 personal reports from the Impact & Insights spec,
 * scoped entirely to the signed-in donor (the report payload itself is
 * already scoped server-side; this screen just renders it).
 *
 * Report 1 (contribution summary) and report 3 (activity snapshot) are
 * combined into one hero + detail-list section since they share almost all
 * of the same underlying fields; reports 2, 4, and 5 (standing, hospitals,
 * trend) each get their own section, matching the spec's requested
 * structure: hero summary -> KPI row -> primary visualisation -> supporting
 * charts -> detailed tables -> explanatory notes.
 */
sealed class MyImpactUiState {
    object Loading : MyImpactUiState()
    data class Error(val message: String) : MyImpactUiState()
    data class Loaded(val report: MyImpactReport) : MyImpactUiState()
}

@Composable
fun MyImpactScreen(
    state: MyImpactUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit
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
                title = "My Impact",
                subtitle = "Your personal contribution to the community blood network.",
                onBack = onBack,
                onRefresh = onRefresh,
                isRefreshing = state is MyImpactUiState.Loading
            )

            when (state) {
                is MyImpactUiState.Loading -> LoadingState()
                is MyImpactUiState.Error -> ErrorState(state.message, onRefresh)
                is MyImpactUiState.Loaded -> MyImpactContent(state.report)
            }
        }
    }
}

@Composable
private fun MyImpactContent(report: MyImpactReport) {
    ContributionSummarySection(report)
    StandingSection(report)
    ActivitySnapshotSection(report)
    HospitalsSection(report)
    TrendSection(report)
}

// --- Report 1: Personal contribution summary ------------------------------

@Composable
private fun ContributionSummarySection(report: MyImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ReportCard(Modifier.fillMaxWidth(), corner = 26.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Your contribution strengthens the community blood network.", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = Ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Blood group ${report.donor.bloodGroup} • ${if (report.donor.isAvailable) "Currently available" else "Currently unavailable"}",
                    fontSize = 12.sp,
                    color = Ink.copy(.6f)
                )
            }
        }
        KpiRow(
            listOf(
                Triple("Donations recorded", "${report.donor.donationCount}", BloodRed),
                Triple("Requests supported", "${report.activity.matchedRequestCount}", DeepGreen),
                Triple("Completed together", "${report.activity.completedRequestCount}", DeepGreen)
            )
        )
        if (report.activity.pendingMatchedCount > 0) {
            NoteStrip("You currently have ${report.activity.pendingMatchedCount} matched request${if (report.activity.pendingMatchedCount == 1) "" else "s"} in progress -- People potentially supported, not a confirmed lives-saved count.")
        } else {
            NoteStrip("\"Requests supported\" and \"Community contribution\" reflect matched/completed requests on this platform -- not a claim of exact lives saved.")
        }
    }
}

// --- Report 2: Personal donor standing ------------------------------------

@Composable
private fun StandingSection(report: MyImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Your Donor Standing")
        ReportCard(Modifier.fillMaxWidth()) {
            TierProgressBar(
                currentTier = report.standing.tier,
                nextTier = report.standing.nextTier,
                donationsToNext = report.standing.donationsToNextTier,
                progress = tierProgressFraction(report)
            )
        }
        KpiRow(
            listOf(
                Triple("Overall rank", "#${report.standing.overallRank}", Ink),
                Triple("Percentile", "${report.standing.overallPercentile.oneDecimal()}%", DeepGreen),
                Triple("In ${report.donor.bloodGroup}", "#${report.standing.bloodGroupRank}", BloodRed)
            )
        )
        NoteStrip("Percentile shows the share of ${report.standing.totalDonors} registered donors with fewer recorded donations than you. Platform average is ${report.standing.platformAverageDonations.oneDecimal()} donations per donor.")
    }
}

private fun tierProgressFraction(report: MyImpactReport): Float {
    val toNext = report.standing.donationsToNextTier ?: return 1f
    val count = report.donor.donationCount
    val span = (count + toNext).coerceAtLeast(1)
    return count.toFloat() / span.toFloat()
}

// --- Report 3: Personal activity snapshot ---------------------------------

@Composable
private fun ActivitySnapshotSection(report: MyImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Activity Snapshot")
        ReportCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SnapshotRow("Registered on", formatDate(report.donor.registeredAt))
                SnapshotRow(
                    "Last donation",
                    report.donor.lastDonatedAt?.let { "${formatDate(it)}${report.donor.daysSinceLastDonation?.let { d -> " ($d days ago)" } ?: ""}" }
                        ?: "Not recorded yet"
                )
                SnapshotRow("Availability", if (report.donor.isAvailable) "Available to donate" else "Currently unavailable")
                SnapshotRow("Most recent matched request", report.activity.mostRecentMatchedRequestAt?.let { formatDate(it) } ?: "No matched requests yet")
                SnapshotRow("Main hospital", report.activity.topHospital ?: "Not enough data yet")
            }
        }
        if (report.donor.donationCount == 0) {
            EmptyState("Your journey starts with one donation", "Once you complete your first donation, your activity snapshot will start filling in here.")
        }
        if (report.activity.matchedRequestCount == 0) {
            EmptyState("No matched requests yet", "When you respond to a nearby request and get matched, it will show up here.")
        }
    }
}

@Composable
private fun SnapshotRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, color = Ink.copy(.65f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
    }
}

// --- Report 4: Personal contribution by hospital --------------------------

@Composable
private fun HospitalsSection(report: MyImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Contribution by Hospital", trailing = if (report.hospitals.isNotEmpty()) "${report.hospitals.size} hospitals" else null)
        if (report.hospitals.isEmpty()) {
            EmptyState("No hospital activity yet", "Hospitals you're matched to will appear here once you respond to a request.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                BarChart(report.hospitals.map { it.hospitalName.ifBlank { "Unspecified hospital" } to it.matchedCount }, tint = DeepGreen)
            }
            NoteStrip("This is an approximate view: hospital names are free text entered when each request was created, so the same hospital typed differently may appear as separate entries. Names are shown exactly as entered and are never renamed or merged.")
        }
    }
}

// --- Report 5: Personal contribution trend --------------------------------

@Composable
private fun TrendSection(report: MyImpactReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Contribution Trend")
        if (report.trend.monthlyMatchedRequests.isEmpty() && report.trend.lastDonationMilestone == null) {
            EmptyState("Not enough activity yet for a trend", "Your matched-request activity over time will appear here as you take part in more requests.")
        } else {
            ReportCard(Modifier.fillMaxWidth()) {
                Text("Matched requests, last 12 months", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                Spacer(Modifier.height(6.dp))
                TrendSparkline(
                    points = report.trend.monthlyMatchedRequests.map { it.count },
                    labels = report.trend.monthlyMatchedRequests.map { it.month },
                    tint = BloodRed
                )
            }
            if (report.trend.monthlyCompletedRequests.isNotEmpty()) {
                ReportCard(Modifier.fillMaxWidth()) {
                    Text("Completed requests, last 12 months", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink.copy(.7f))
                    Spacer(Modifier.height(6.dp))
                    TrendSparkline(
                        points = report.trend.monthlyCompletedRequests.map { it.count },
                        labels = report.trend.monthlyCompletedRequests.map { it.month },
                        tint = DeepGreen
                    )
                }
            }
        }
        if (report.trend.lastDonationMilestone != null) {
            NoteStrip("${report.trend.lastDonationMilestone} — shown as a single milestone, not a fabricated donation history. This app records a running donation count, not a full per-donation timeline.")
        } else {
            NoteStrip("Trend lines above reflect matched/completed request activity, not the donation_count counter -- a lifetime donation history isn't available from current data.")
        }
    }
}

private fun formatDate(iso: String): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val cleaned = iso.substringBefore("Z").substringBefore("+").substringBefore(".")
        parser.timeZone = TimeZone.getTimeZone("UTC")
        val date = parser.parse(cleaned) ?: return iso
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(date)
    } catch (e: Exception) {
        iso
    }
}
