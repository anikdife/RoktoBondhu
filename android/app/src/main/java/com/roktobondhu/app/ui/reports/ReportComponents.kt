package com.roktobondhu.app.ui.reports

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roktobondhu.app.ui.theme.BloodRed
import com.roktobondhu.app.ui.theme.DeepGreen
import com.roktobondhu.app.ui.theme.Ink
import kotlin.math.max

/**
 * Shared, reusable Compose building blocks for the "Impact & Insights"
 * reporting screens (My Impact + Community Impact). Deliberately its own
 * file, separate from ui/home/HomeScreen.kt, so this additive feature never
 * edits a file other parties may be concurrently changing -- but it
 * intentionally mirrors HomeScreen.kt's visual language (glass cards,
 * soft shadows, the BloodRed/DeepGreen/Ink palette from ui/theme/Theme.kt,
 * rounded corners, gradients) so the new screens feel like part of the
 * same app rather than a bolted-on admin dashboard.
 *
 * There is no charting library anywhere in this project (confirmed via
 * build.gradle.kts) and the spec explicitly asks to avoid unnecessary
 * dependencies, so every "chart" below is a small, dependency-free Canvas
 * composable -- consistent with HomeScreen.kt's own hand-drawn Gauge/
 * PulseLine/DropIcon components.
 */

private val CardWhite = Color(0xFFFFFFFF)
private val MintTint = Color(0xFFEAF6E6)
private val LineGreen = Color(0xFF9BC890)

@Composable
fun ReportCard(
    modifier: Modifier = Modifier,
    corner: Dp = 22.dp,
    accent: Color = LineGreen.copy(alpha = .35f),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Column(
        modifier
            .shadow(16.dp, shape, clip = false, ambientColor = DeepGreen.copy(.18f), spotColor = Color(0xFF0C4F32).copy(.20f))
            .background(
                Brush.linearGradient(
                    listOf(CardWhite, Color(0xFFF9FFF6), MintTint, accent.copy(alpha = .14f)),
                    Offset.Zero,
                    Offset(900f, 1200f)
                ),
                shape
            )
            .border(1.dp, Brush.linearGradient(listOf(Color.White, accent.copy(.5f))), shape)
            .padding(16.dp)
    ) { content() }
}

/** Premium header for a report category page: title, short description, and
 *  an optional refresh action -- reused by both My Impact and Community
 *  Impact so the two screens share one visual identity. */
@Composable
fun ReportHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).shadow(6.dp, RoundedCornerShape(14.dp))
                    .background(Color.White.copy(.78f), RoundedCornerShape(14.dp))
                    .border(1.dp, Color.White, RoundedCornerShape(14.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Ink.copy(.82f)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Black, fontSize = 21.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp, color = Ink.copy(.62f), maxLines = 2)
            }
            if (onRefresh != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(40.dp).shadow(6.dp, RoundedCornerShape(14.dp))
                        .background(Color.White.copy(.78f), RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White, RoundedCornerShape(14.dp))
                        .clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    if (isRefreshing) CircularProgressIndicator(Modifier.size(18.dp), color = DeepGreen, strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, "Refresh", tint = DeepGreen)
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(16.dp).background(Brush.verticalGradient(listOf(BloodRed, DeepGreen)), RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Ink, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, fontSize = 11.sp, color = Ink.copy(.55f))
    }
}

/** A single KPI figure -- the small "hero number" cards used across every
 *  report (e.g. "Total donations", "Match rate"). */
@Composable
fun KpiCard(label: String, value: String, tint: Color = DeepGreen, modifier: Modifier = Modifier, caption: String? = null) {
    ReportCard(modifier.height(if (caption != null) 96.dp else 82.dp), corner = 18.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text(value, fontWeight = FontWeight.Black, fontSize = 22.sp, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, fontSize = 11.sp, color = Ink.copy(.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption != null) Text(caption, fontSize = 10.sp, color = Ink.copy(.45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Wrapping row of KPI cards -- lets a report show 3, 4, or 5 headline
 *  figures without a fixed-column grid fighting varying content. */
@Composable
fun KpiRow(items: List<Triple<String, String, Color>>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, value, tint) -> KpiCard(label, value, tint, Modifier.weight(1f)) }
    }
}

/** A friendly, motivating empty state instead of a blank chart -- used for
 *  donors with zero donations/matches/unset location, per the spec's
 *  explicit "meaningful empty states" requirement. */
@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier) {
    ReportCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(message, fontSize = 12.sp, color = Ink.copy(.6f), textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = BloodRed)
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    ReportCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Couldn't load this report", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Ink)
            Spacer(Modifier.height(4.dp))
            Text(message, fontSize = 12.sp, color = Ink.copy(.6f), textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "Tap to retry",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier
                    .background(BloodRed, RoundedCornerShape(12.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }
    }
}

/** A small explanatory note strip -- used for the mandatory "current demand
 *  is not inventory", "hospital names may vary", "current-state metrics
 *  only" disclosures the spec requires next to specific metrics. */
@Composable
fun NoteStrip(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(DeepGreen.copy(.07f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, fontSize = 11.sp, color = Ink.copy(.68f), lineHeight = 15.sp)
    }
}

/** A labelled progress bar toward the next donor tier. */
@Composable
fun TierProgressBar(currentTier: String, nextTier: String?, donationsToNext: Int?, progress: Float, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing), label = "tier-progress")
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(currentTier, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = DeepGreen)
            Spacer(Modifier.weight(1f))
            if (nextTier != null && donationsToNext != null) {
                Text("$donationsToNext to $nextTier", fontSize = 11.sp, color = Ink.copy(.6f))
            } else {
                Text("Top tier reached", fontSize = 11.sp, color = Ink.copy(.6f))
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(10.dp).background(Ink.copy(.08f), RoundedCornerShape(6.dp))) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(animated)
                    .background(Brush.horizontalGradient(listOf(DeepGreen, Color(0xFF34C267))), RoundedCornerShape(6.dp))
            )
        }
    }
}

// --- Charts (dependency-free Canvas primitives) ---------------------------

/** Simple horizontal bar chart -- one row per entry, bar length proportional
 *  to the max value in the set. Used for blood-group distributions, request
 *  status breakdowns, hospital summaries, etc. */
@Composable
fun BarChart(entries: List<Pair<String, Int>>, tint: Color = BloodRed, modifier: Modifier = Modifier, maxRows: Int = 8) {
    if (entries.isEmpty()) return
    val shown = entries.take(maxRows)
    val max = max(1, shown.maxOf { it.second })
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { (label, value) ->
            val fraction = value.toFloat() / max.toFloat()
            val animated by animateFloatAsState(fraction, tween(650, easing = FastOutSlowInEasing), label = "bar-$label")
            Column {
                Row(Modifier.fillMaxWidth()) {
                    Text(label, fontSize = 12.sp, color = Ink.copy(.75f), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$value", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth().height(9.dp).background(Ink.copy(.07f), RoundedCornerShape(5.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(animated.coerceIn(0.02f, 1f)).background(Brush.horizontalGradient(listOf(tint.copy(.75f), tint)), RoundedCornerShape(5.dp)))
                }
            }
        }
    }
}

/** Donut/ring chart with a centered total -- used for status/tier
 *  distributions where showing proportion-of-whole matters more than
 *  exact rank. */
@Composable
fun DonutChart(entries: List<Pair<String, Int>>, colors: List<Color>, modifier: Modifier = Modifier, centerLabel: String = "Total") {
    val total = entries.sumOf { it.second }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 16.dp.toPx()
                val pad = stroke / 2 + 2.dp.toPx()
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                var startAngle = -90f
                if (total <= 0) {
                    drawArc(Ink.copy(.10f), 0f, 360f, false, Offset(pad, pad), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                } else {
                    entries.forEachIndexed { i, (_, value) ->
                        val sweep = 360f * value / total
                        drawArc(colors[i % colors.size], startAngle, sweep, false, Offset(pad, pad), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                        startAngle += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$total", fontWeight = FontWeight.Black, fontSize = 20.sp, color = Ink)
                Text(centerLabel, fontSize = 10.sp, color = Ink.copy(.55f))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            entries.forEachIndexed { i, (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(colors[i % colors.size], CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(label, fontSize = 12.sp, color = Ink.copy(.78f), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$value", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
            }
        }
    }
}

/** Minimal line/sparkline chart for a monthly/daily count series. Draws a
 *  single milestone dot instead of a line when there's only one data point,
 *  so a lone historical donation is never rendered as a fabricated trend. */
@Composable
fun TrendSparkline(points: List<Int>, labels: List<String>, tint: Color = DeepGreen, modifier: Modifier = Modifier) {
    if (points.isEmpty()) return
    val max = max(1, points.max())
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            if (points.size == 1) {
                drawCircle(tint, 7.dp.toPx(), Offset(size.width / 2, size.height * (1f - points[0].toFloat() / max)))
                return@Canvas
            }
            val stepX = size.width / (points.size - 1).coerceAtLeast(1)
            val path = androidx.compose.ui.graphics.Path()
            points.forEachIndexed { i, v ->
                val x = i * stepX
                val y = size.height * (1f - v.toFloat() / max)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, tint, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            points.forEachIndexed { i, v ->
                val x = i * stepX
                val y = size.height * (1f - v.toFloat() / max)
                drawCircle(tint, 3.5.dp.toPx(), Offset(x, y))
            }
        }
        if (labels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(labels.first(), fontSize = 10.sp, color = Ink.copy(.5f))
                if (labels.size > 1) Text(labels.last(), fontSize = 10.sp, color = Ink.copy(.5f))
            }
        }
    }
}

/** Coarse heat-grid renderer for privacy-safe, grid-bucketed geo data
 *  (already aggregated server-side -- this never receives individual donor
 *  or requester coordinates). Renders relative intensity as cell opacity;
 *  it is intentionally not a real map, since adding a new mapping
 *  dependency is out of scope for this feature. */
@Composable
fun HeatGrid(cells: List<Triple<Double, Double, Int>>, tint: Color = BloodRed, modifier: Modifier = Modifier) {
    if (cells.isEmpty()) return
    val lats = cells.map { it.first }
    val lngs = cells.map { it.second }
    val minLat = lats.min(); val maxLat = lats.max()
    val minLng = lngs.min(); val maxLng = lngs.max()
    val latSpan = (maxLat - minLat).takeIf { it > 0.0001 } ?: 1.0
    val lngSpan = (maxLng - minLng).takeIf { it > 0.0001 } ?: 1.0
    val maxCount = max(1, cells.maxOf { it.third })
    Canvas(modifier.fillMaxWidth().height(180.dp).background(Ink.copy(.04f), RoundedCornerShape(16.dp))) {
        val cellSize = 22.dp.toPx()
        cells.forEach { (lat, lng, count) ->
            val nx = ((lng - minLng) / lngSpan).toFloat()
            val ny = 1f - ((lat - minLat) / latSpan).toFloat()
            val x = nx * (size.width - cellSize)
            val y = ny * (size.height - cellSize)
            val intensity = (0.25f + 0.75f * (count.toFloat() / maxCount)).coerceIn(0.25f, 1f)
            drawCircle(tint.copy(alpha = intensity), cellSize / 2, Offset(x + cellSize / 2, y + cellSize / 2))
        }
    }
}

fun Int.withCommas(): String = "%,d".format(this)
fun Double.oneDecimal(): String = "%.1f".format(this)
