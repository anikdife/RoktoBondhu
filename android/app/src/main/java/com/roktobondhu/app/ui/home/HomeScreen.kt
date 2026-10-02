package com.roktobondhu.app.ui.home

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.activity.compose.BackHandler
import com.roktobondhu.app.R
import com.roktobondhu.app.model.BloodRequest
import com.roktobondhu.app.ui.theme.BloodRed
import com.roktobondhu.app.ui.theme.DeepGreen
import com.roktobondhu.app.ui.theme.Ink
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val PageGreen = Color(0xFFF1FAEE)
private val SoftGreen = Color(0xFFE4F4DF)
private val LineGreen = Color(0xFF9BC890)
private val BrightRed = Color(0xFFF01822)
private val ListEmerald = Color(0xFF064E3B)
private val ListCard = Color(0xFFE8F5ED)
private val DynaPuffWordmark = FontFamily(Font(R.font.dynapuff_variable, FontWeight.Bold))

private data class RegionDonorTestData(
    val regionRes: Int,
    val donors: Int,
    val x: Float,
    val y: Float
)

private val regionDonorTestData = listOf(
    RegionDonorTestData(R.string.region_rangpur, 2_180, .29f, .12f),
    RegionDonorTestData(R.string.region_rajshahi, 2_760, .17f, .34f),
    RegionDonorTestData(R.string.region_mymensingh, 1_940, .43f, .28f),
    RegionDonorTestData(R.string.region_sylhet, 1_680, .63f, .31f),
    RegionDonorTestData(R.string.region_dhaka, 3_520, .42f, .43f),
    RegionDonorTestData(R.string.region_khulna, 2_240, .22f, .60f),
    RegionDonorTestData(R.string.region_barishal, 1_460, .40f, .67f),
    RegionDonorTestData(R.string.region_chattogram, 2_980, .59f, .62f)
)
private const val DONOR_SNAPSHOT_INTERVAL_MS = 5L * 60L * 1_000L

/**
 * Deterministic placeholder snapshots: every device shows the same modest
 * five-minute variation. Replace this provider with regional API totals when
 * live aggregation is available; the map rendering and refresh clock remain.
 */
private fun donorSnapshot(bucket: Long): List<RegionDonorTestData> =
    regionDonorTestData.mapIndexed { index, region ->
        val amplitude = 8 + (index % 4) * 3
        val phase = bucket * .37 + index * 1.91
        region.copy(donors = region.donors + (kotlin.math.sin(phase) * amplitude).roundToInt())
    }

private enum class HomeListPage { NearbyRequests, RequestHistory }

data class HomeUiState(
    val donorName: String = "",
    val isAvailable: Boolean = false,
    val donationCount: Int = 0,
    val nearbyRequests: List<BloodRequest> = emptyList(),
    val myRequests: List<BloodRequest> = emptyList(),
    val isLoadingNearby: Boolean = true,
    val lastReceivedAt: String? = null,
    val lastDonatedAt: String? = null
)

@Composable
fun RoktoBondhuHome(
    state: HomeUiState,
    onToggleAvailability: () -> Unit,
    onOpenProfile: () -> Unit,
    onUpdateLocation: () -> Unit,
    onSignOut: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onDeleteAccount: () -> Unit,
    onRespond: (BloodRequest) -> Unit,
    onViewProof: (BloodRequest) -> Unit,
    onOpenPendingRequest: (BloodRequest) -> Unit,
    onQuickRequest: () -> Unit,
    openActiveRequestsInitially: Boolean = false,
    onComingSoon: () -> Unit,
    onOpenMyImpact: () -> Unit = onComingSoon,
    onOpenCommunityImpact: () -> Unit = onComingSoon,
    onToggleLanguage: () -> Unit = {}
) {
    var fullPage by remember { mutableStateOf<HomeListPage?>(null) }
    BackHandler(enabled = fullPage != null) { fullPage = null }
    fullPage?.let { page ->
        HomeRequestListPage(
            page = page,
            requests = if (page == HomeListPage.NearbyRequests) state.nearbyRequests else state.myRequests,
            onBack = { fullPage = null },
            onRespond = onRespond,
            onViewProof = onViewProof,
            onOpenPending = onOpenPendingRequest
        )
        return
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(
                listOf(Color(0xFFFFFEFA), Color(0xFFF4FBF1), Color(0xFFE4F3DF)),
                Offset.Zero,
                Offset(1000f, 1800f)
            )
        ).windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Entrance(0) { Header(onOpenProfile, onUpdateLocation, onSignOut, onPrivacyPolicy, onDeleteAccount, onOpenMyImpact, onOpenCommunityImpact, onToggleLanguage) }
            Entrance(1) { ProfileCard(state.donorName, state.isAvailable, state.donationCount, onToggleAvailability, onOpenProfile) }
            Entrance(2) {
                MyRequestSummary(
                    requests = state.myRequests,
                    onOpenPending = onOpenPendingRequest,
                    onCreateRequest = onQuickRequest,
                    openInitially = openActiveRequestsInitially,
                    lastReceivedAt = state.lastReceivedAt,
                    lastDonatedAt = state.lastDonatedAt,
                    onOpenHistory = { fullPage = HomeListPage.RequestHistory }
                )
            }
            Entrance(3) {
                BangladeshRequestMap(
                    requests = state.nearbyRequests,
                    isLoading = state.isLoadingNearby,
                    onOpenAllRequests = { fullPage = HomeListPage.NearbyRequests }
                )
            }
            Entrance(4) { ImpactCard(state.donationCount) }
            Entrance(5) { CommunityPulse() }
            Entrance(6) { FindCentersCard(onComingSoon) }
        }
        QuickRequestFab(
            onQuickRequest = onQuickRequest,
            modifier = Modifier.align(Alignment.BottomEnd)
        )
    }
}

@Composable
private fun HomeRequestListPage(
    page: HomeListPage,
    requests: List<BloodRequest>,
    onBack: () -> Unit,
    onRespond: (BloodRequest) -> Unit,
    onViewProof: (BloodRequest) -> Unit,
    onOpenPending: (BloodRequest) -> Unit
) {
    val isNearby = page == HomeListPage.NearbyRequests
    val sorted = if (isNearby) {
        requests.sortedWith(compareBy<BloodRequest> { it.distanceMeters ?: Double.MAX_VALUE }.thenByDescending { it.createdAt })
    } else requests.sortedByDescending { it.createdAt }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF043D32), Color(0xFF087259), Color(0xFFB9DFC9)), endY = 1900f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Canvas(Modifier.fillMaxSize().alpha(.34f)) {
            drawCircle(Color(0xFF34D399), radius = size.width * .55f, center = Offset(size.width * 1.02f, size.height * .08f))
            drawCircle(Color.White.copy(.16f), radius = size.width * .36f, center = Offset(-size.width * .08f, size.height * .42f))
            drawCircle(Color(0xFF006A4E).copy(.48f), radius = size.width * .65f, center = Offset(size.width * .85f, size.height * .92f))
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(46.dp)
                        .shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(.22f), spotColor = Color.Black.copy(.30f))
                        .background(Color.White.copy(.13f), RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(.28f), RoundedCornerShape(16.dp))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (isNearby) R.string.requests_near_you else R.string.my_request_history),
                        color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = .25.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(if (isNearby) R.string.active_incoming_requests_fmt else R.string.total_requests_all_time_fmt, sorted.size),
                        color = Color.White.copy(.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    Modifier.size(48.dp)
                        .background(
                            Brush.linearGradient(
                                if (isNearby) listOf(Color(0xFFFF5A62), Color(0xFFCC1023))
                                else listOf(Color(0xFF5EE3AC), Color(0xFF11A875))
                            ), RoundedCornerShape(17.dp)
                        )
                        .border(1.dp, Color.White.copy(.30f), RoundedCornerShape(17.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (isNearby) Icons.Default.Bloodtype else Icons.Default.Receipt, null, tint = Color.White)
                }
            }

            if (sorted.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.fillMaxWidth()
                            .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = Color.Black.copy(.20f), spotColor = Color.Black.copy(.26f))
                            .background(ListCard.copy(.94f), RoundedCornerShape(28.dp))
                            .border(1.5.dp, Color.White.copy(.75f), RoundedCornerShape(28.dp))
                            .padding(horizontal = 24.dp, vertical = 42.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.size(68.dp).background(Color.White.copy(.72f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Bloodtype, null, tint = BrightRed.copy(.72f), modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(if (isNearby) R.string.no_incoming_requests else R.string.history_empty_home),
                            color = ListEmerald, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.ready_for_next_update), color = ListEmerald.copy(.58f), fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(17.dp)
                ) {
                    items(sorted, key = { it.id }) { request ->
                        FullWidthRequestCard(request, isNearby, onRespond, onViewProof, onOpenPending)
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                }
            }
        }
    }
}

@Composable
private fun FullWidthRequestCard(
    request: BloodRequest,
    nearbyMode: Boolean,
    onRespond: (BloodRequest) -> Unit,
    onViewProof: (BloodRequest) -> Unit,
    onOpenPending: (BloodRequest) -> Unit
) {
    val statusStyle = historyStatusStyle(request.status)
    val canOpen = !nearbyMode && (request.status == "PENDING" || request.status == "MATCHED")
    val shape = RoundedCornerShape(25.dp)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().offset(x = 5.dp, y = 7.dp).background(Color(0xFF024332).copy(.45f), shape))
        Box(Modifier.matchParentSize().offset(x = (-2).dp, y = (-2).dp).background(Color.White.copy(.28f), shape))
        Column(
            Modifier.fillMaxWidth()
                .shadow(5.dp, shape, ambientColor = Color.Black.copy(.11f), spotColor = Color.Black.copy(.15f))
                .background(Brush.linearGradient(listOf(Color(0xFFF3FBF6), ListCard, Color(0xFFD7EBDD))), shape)
                .border(1.4.dp, Color.White.copy(.88f), shape)
                .clip(shape)
                .clickable(enabled = canOpen) { onOpenPending(request) }
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(76.dp)
                        .shadow(7.dp, RoundedCornerShape(22.dp), ambientColor = ListEmerald.copy(.20f), spotColor = ListEmerald.copy(.25f))
                        .background(
                            Brush.linearGradient(
                                if (nearbyMode) listOf(Color(0xFFFFE8E6), Color(0xFFFFC4C1))
                                else listOf(Color.White.copy(.92f), Color(0xFFC9E7D5))
                            ), RoundedCornerShape(22.dp)
                        )
                        .border(1.2.dp, Color.White.copy(.92f), RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        DropIcon(20.dp)
                        Text(request.bloodGroup.ifBlank { "--" }, color = BrightRed, fontSize = 21.sp, fontWeight = FontWeight.Black)
                        Text(bagsText(request.bagsNeeded), color = ListEmerald.copy(.62f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (!nearbyMode) {
                        Box(Modifier.background(statusStyle.background, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 4.dp)) {
                            Text(statusStyle.label.uppercase(), color = statusStyle.foreground, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                    } else {
                        Text(stringResource(R.string.nearby_request), color = BrightRed, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = .9.sp)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        request.hospitalName.ifBlank { "Hospital not specified" }, color = Color(0xFF103D31),
                        fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (nearbyMode) Icons.Default.LocationOn else Icons.Default.CalendarToday, null, tint = ListEmerald.copy(.60f), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (nearbyMode) "${distanceText(request.distanceMeters)} · ${historyDateText(request.createdAt)}"
                            else "${historyDateText(request.createdAt)} · ${bagsText(request.bagsNeeded)}",
                            color = ListEmerald.copy(.66f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (nearbyMode) {
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (request.hasRequisitionProof) {
                        OutlinedButton(
                            onClick = { onViewProof(request) }, modifier = Modifier.weight(.82f).height(42.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ListEmerald),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text(stringResource(R.string.view_proof), fontSize = 9.sp, fontWeight = FontWeight.Black) }
                    }
                    Button(
                        onClick = { onRespond(request) }, modifier = Modifier.weight(1.18f).height(42.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrightRed),
                        contentPadding = PaddingValues(horizontal = 12.dp), shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 5.dp, pressedElevation = 1.dp)
                    ) {
                        Icon(Icons.Default.Favorite, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.respond), fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                }
            } else if (canOpen) {
                Spacer(Modifier.height(11.dp))
                Row(
                    Modifier.fillMaxWidth().background(Color.White.copy(.52f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).background(DeepGreen, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.open_live_request), Modifier.weight(1f), color = DeepGreen, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = .35.sp)
                    Icon(Icons.Default.ChevronRight, null, tint = DeepGreen, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
/** Staggered fade + rise-in entrance for a top-level Home section. Purely
 *  decorative choreography -- runs once on first composition, doesn't touch
 *  any click/nav behaviour underneath. */
@Composable
private fun Entrance(order: Int, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(65L * order); visible = true }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(520, easing = FastOutSlowInEasing), label = "entrance-alpha")
    val offsetY by animateFloatAsState(if (visible) 0f else 34f, tween(560, easing = FastOutSlowInEasing), label = "entrance-y")
    Box(Modifier.graphicsLayer { translationY = offsetY; this.alpha = alpha }) { content() }
}

/** Smoothly counts a stat up to [target] whenever it changes, instead of the
 *  number just popping into place -- a small "alive" touch, purely visual. */
@Composable
private fun animatedCount(target: Int): Int {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) { anim.animateTo(target.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
    return anim.value.roundToInt()
}

@Composable
private fun Header(
    onProfile: () -> Unit,
    onUpdateLocation: () -> Unit,
    onSignOut: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onDeleteAccount: () -> Unit,
    onOpenMyImpact: () -> Unit = {},
    onOpenCommunityImpact: () -> Unit = {},
    onToggleLanguage: () -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            GlassIcon(Icons.Default.Menu, { menuExpanded = true }, 40.dp)
            DropdownMenu(menuExpanded, { menuExpanded = false }) {
                Text(
                    stringResource(R.string.impact_and_insights),
                    color = DeepGreen,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp,
                    letterSpacing = .6.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                DropdownMenuItem({ Text(stringResource(R.string.my_impact)) }, onClick = { menuExpanded = false; onOpenMyImpact() })
                DropdownMenuItem({ Text(stringResource(R.string.community_impact)) }, onClick = { menuExpanded = false; onOpenCommunityImpact() })
                DropdownMenuItem({ Text(stringResource(R.string.switch_language)) }, onClick = { menuExpanded = false; onToggleLanguage() })
            }
        }
        Spacer(Modifier.width(8.dp))
        BrandMark()
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.brand_rokto),
                    color = BrightRed,
                    fontFamily = DynaPuffWordmark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = (-.35).sp,
                    maxLines = 1
                )
                Text(
                    stringResource(R.string.brand_bondhu),
                    color = DeepGreen,
                    fontFamily = DynaPuffWordmark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = (-.35).sp,
                    maxLines = 1
                )
            }
            Text(stringResource(R.string.home_brand_tagline), color = Ink.copy(.58f), fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }

        Box {
            GlassIcon(Icons.Outlined.Person, { expanded = true }, 40.dp)
            DropdownMenu(expanded, { expanded = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.my_donor_card)) }, onClick = { expanded = false; onProfile() })
                DropdownMenuItem({ Text(stringResource(R.string.update_my_location)) }, onClick = { expanded = false; onUpdateLocation() })
                DropdownMenuItem({ Text(stringResource(R.string.privacy_policy)) }, onClick = { expanded = false; onPrivacyPolicy() })
                DropdownMenuItem({ Text(stringResource(R.string.delete_account)) }, onClick = { expanded = false; onDeleteAccount() })
                DropdownMenuItem({ Text(stringResource(R.string.sign_out)) }, onClick = { expanded = false; onSignOut() })
            }
        }
    }
}

/** Exact Compose rendering of rokto_bondhu_logo_v3.svg (680 × 680 viewBox). */
@Composable
private fun BrandMark() {
    Canvas(Modifier.size(45.dp)) {
        val scale = size.minDimension / 680f
        val drop = Path().apply {
            moveTo(340f * scale, 140f * scale)
            cubicTo(340f * scale, 140f * scale, 200f * scale, 330f * scale, 200f * scale, 400f * scale)
            cubicTo(200f * scale, 477.32f * scale, 262.68f * scale, 540f * scale, 340f * scale, 540f * scale)
            cubicTo(417.32f * scale, 540f * scale, 480f * scale, 477.32f * scale, 480f * scale, 400f * scale)
            cubicTo(480f * scale, 330f * scale, 340f * scale, 140f * scale, 340f * scale, 140f * scale)
            close()
        }
        drawPath(
            drop,
            Brush.linearGradient(
                listOf(Color(0xFFFF8A7A), Color(0xFFE63946), Color(0xFFA10D1C)),
                start = Offset(220f * scale, 170f * scale),
                end = Offset(470f * scale, 540f * scale)
            )
        )
        withTransform({ rotate(-25f, Offset(278f * scale, 258f * scale)) }) {
            drawOval(
                Color.White.copy(alpha = .28f),
                topLeft = Offset(236f * scale, 192f * scale),
                size = Size(84f * scale, 132f * scale)
            )
        }
        val heartbeat = Path().apply {
            moveTo(235f * scale, 462f * scale)
            lineTo(275f * scale, 462f * scale)
            lineTo(295f * scale, 428f * scale)
            lineTo(320f * scale, 496f * scale)
            lineTo(345f * scale, 448f * scale)
            lineTo(365f * scale, 462f * scale)
            lineTo(445f * scale, 462f * scale)
        }
        drawPath(
            heartbeat,
            Color.White.copy(alpha = .9f),
            style = Stroke(9f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun ProfileCard(name: String, available: Boolean, donationCount: Int, onToggle: () -> Unit, onProfile: () -> Unit) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val milestone = 5
    val ringFraction = if (donationCount > 0 && donationCount % milestone == 0) 1f else (donationCount % milestone) / milestone.toFloat()
    val animatedRing by animateFloatAsState(ringFraction, tween(900, easing = FastOutSlowInEasing), label = "avatar-ring")
    val greeting = stringResource(when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 0..11 -> R.string.good_morning
        in 12..16 -> R.string.good_afternoon
        else -> R.string.good_evening
    })
    GlassCard(Modifier.fillMaxWidth().height(88.dp), corner = 24.dp, onClick = onProfile) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 3.5.dp.toPx(); val pad = 3.dp.toPx()
                    val ringSize = Size(size.width - pad * 2, size.height - pad * 2)
                    drawArc(Color(0xFFD7DED5), -90f, 360f, false, Offset(pad, pad), ringSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(Brush.sweepGradient(listOf(Color(0xFFFF4B4F), BrightRed, Color(0xFFC70710))), -90f, 360f * animatedRing, false, Offset(pad, pad), ringSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Box(
                    Modifier.size(57.dp).shadow(8.dp, CircleShape).background(
                        Brush.radialGradient(listOf(Color.White, Color(0xFFDDF1D7))), CircleShape
                    ).border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center
                ) {
                    Text(initial, color = DeepGreen, fontWeight = FontWeight.Black, fontSize = 26.sp)
                    Box(
                        Modifier.size(15.dp).align(Alignment.BottomEnd)
                            .background(if (available) Color(0xFF35AF28) else BloodRed, CircleShape)
                            .border(2.dp, Color.White, CircleShape).clickable(onClick = onToggle)
                    )
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(greeting, color = Ink.copy(.78f), fontSize = 12.sp)
                Text(name.ifBlank { stringResource(R.string.donor_default_name) }, color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
                    DropIcon(13.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(if (available) R.string.active_donor else R.string.unavailable), color = if (available) DeepGreen else BloodRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Icon(Icons.Default.ChevronRight, null, tint = Ink.copy(.78f), modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun MyRequestSummary(
    requests: List<BloodRequest>,
    onOpenPending: (BloodRequest) -> Unit,
    onCreateRequest: () -> Unit,
    openInitially: Boolean = false,
    lastReceivedAt: String? = null,
    lastDonatedAt: String? = null,
    onOpenHistory: () -> Unit
) {
    val active = requests
        .filter { it.status == "PENDING" || it.status == "MATCHED" }
        .sortedBy { if (it.status == "MATCHED") 0 else 1 }
    val matchedCount = active.count { it.status == "MATCHED" }
    val waitingCount = active.count { it.status == "PENDING" }
    var showActiveList by remember { mutableStateOf(openInitially) }
    val shape = RoundedCornerShape(25.dp)
    val pulse = rememberInfiniteTransition(label = "active-request-card")
    val glow by pulse.animateFloat(
        .58f,
        1f,
        infiniteRepeatable(tween(1050, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "active-request-glow"
    )

    if (showActiveList) {
        ActiveRequestListDialog(
            requests = active,
            onDismiss = { showActiveList = false },
            onOpen = { request -> showActiveList = false; onOpenPending(request) }
        )
    }


    Box(
        Modifier.fillMaxWidth().height(136.dp)
            .shadow(19.dp, shape, ambientColor = BrightRed.copy(.20f), spotColor = DeepGreen.copy(.17f))
            .background(
                Brush.linearGradient(
                    listOf(Color.White.copy(.98f), Color(0xFFFFF0EF).copy(.96f), Color(0xFFEAF7E6).copy(.94f)),
                    Offset.Zero,
                    Offset(900f, 520f)
                ),
                shape
            )
            .border(
                1.25.dp,
                Brush.linearGradient(listOf(Color.White, Color(0xFFFFBEB8).copy(.72f), Color(0xFFA1D09A).copy(.70f))),
                shape
            )
            .clip(shape)
            .padding(7.dp)
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(BrightRed.copy(.075f), 72.dp.toPx(), Offset(size.width * .05f, size.height * 1.04f))
            drawCircle(DeepGreen.copy(.07f), 68.dp.toPx(), Offset(size.width * .98f, size.height * .02f))
            drawLine(Color.White.copy(.76f), Offset(18.dp.toPx(), 1.dp.toPx()), Offset(size.width - 22.dp.toPx(), 1.dp.toPx()), 1.dp.toPx(), StrokeCap.Round)
        }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(25.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(22.dp).background(BrightRed.copy(.11f), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Bloodtype, null, tint = BrightRed, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.my_blood_requests), color = Ink.copy(.72f), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = .72.sp)
                Spacer(Modifier.width(7.dp))
                HistoryTicker(lastReceivedAt, lastDonatedAt, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(.01f))
                if (active.isNotEmpty()) {
                    Box(
                        Modifier.size(6.dp).graphicsLayer {
                            scaleX = .78f + glow * .22f
                            scaleY = .78f + glow * .22f
                        }.background(BrightRed.copy(.58f + glow * .42f), CircleShape)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.attention), color = BrightRed, fontSize = 7.sp, fontWeight = FontWeight.Black, letterSpacing = .65.sp)
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.weight(1.7f).fillMaxHeight()
                        .shadow(9.dp, RoundedCornerShape(19.dp), ambientColor = BrightRed.copy(.22f), spotColor = BrightRed.copy(.28f))
                        .background(
                            if (active.isNotEmpty()) Brush.linearGradient(listOf(Color(0xFFFFF0EF), Color(0xFFFFD4D1), Color(0xFFFFB1AE).copy(.90f)))
                            else Brush.linearGradient(listOf(Color(0xFFF4FAF1), Color(0xFFDFF1DA), Color.White)),
                            RoundedCornerShape(19.dp)
                        )
                        .border(1.dp, Color.White.copy(.96f), RoundedCornerShape(19.dp))
                        .clip(RoundedCornerShape(19.dp))
                        .clickable {
                            when (active.size) {
                                0 -> onCreateRequest()
                                1 -> onOpenPending(active.first())
                                else -> showActiveList = true
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(45.dp), contentAlignment = Alignment.Center) {
                            if (active.isNotEmpty()) {
                                Box(
                                    Modifier.size(35.dp).graphicsLayer {
                                        scaleX = .88f + glow * .12f
                                        scaleY = .88f + glow * .12f
                                        alpha = .16f + glow * .17f
                                    }.background(BrightRed, CircleShape)
                                )
                            }
                            Text(
                                animatedCount(active.size).toString(),
                                color = if (active.isNotEmpty()) BrightRed else DeepGreen,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.active), color = if (active.isNotEmpty()) BrightRed else DeepGreen, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = .75.sp)
                            Text(
                                if (active.isNotEmpty()) stringResource(R.string.matched_waiting_counts_fmt, matchedCount, waitingCount) else stringResource(R.string.nothing_open),
                                color = Ink.copy(.76f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                when {
                                    active.size > 1 -> stringResource(R.string.tap_view_all)
                                    active.size == 1 -> stringResource(R.string.tap_live_status)
                                    else -> stringResource(R.string.tap_request_blood)
                                },
                                color = Ink.copy(.50f),
                                fontSize = 8.sp,
                                maxLines = 1
                            )
                        }
                        Icon(
                            when {
                                active.size > 1 -> Icons.Default.List
                                active.size == 1 -> Icons.Default.ChevronRight
                                else -> Icons.Default.Add
                            },
                            contentDescription = stringResource(R.string.open_active_requests),
                            tint = if (active.isNotEmpty()) BrightRed else DeepGreen,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .shadow(8.dp, RoundedCornerShape(19.dp), ambientColor = DeepGreen.copy(.18f), spotColor = DeepGreen.copy(.23f))
                        .background(
                            Brush.linearGradient(listOf(Color.White.copy(.97f), Color(0xFFE3F3DF), Color(0xFFC9E6C4).copy(.88f))),
                            RoundedCornerShape(19.dp)
                        )
                        .border(1.dp, Color.White.copy(.96f), RoundedCornerShape(19.dp))
                        .clip(RoundedCornerShape(19.dp))
                        .clickable(onClick = onOpenHistory),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(animatedCount(requests.size).toString(), color = DeepGreen, fontSize = 27.sp, fontWeight = FontWeight.Black)
                        Text(stringResource(R.string.total), color = DeepGreen.copy(.90f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .8.sp)
                        Text(stringResource(R.string.all_time), color = Ink.copy(.47f), fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = .35.sp)
                    }
                }
            }
        }
    }
}

/** Tiny auto-cycling ticker sitting beside the "MY BLOOD REQUESTS" header
 *  label: alternates between the last-received and last-donated dates on a
 *  timer (tap to advance early), sliding/fading like a mini odometer. Lives
 *  entirely inside the existing 25dp header row, so the card never grows. */
@Composable
private fun HistoryTicker(lastReceivedAt: String?, lastDonatedAt: String?, modifier: Modifier = Modifier) {
    var showingReceived by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_600L)
            showingReceived = !showingReceived
        }
    }
    val tint by animateColorAsState(if (showingReceived) BrightRed else DeepGreen, tween(450), label = "ticker-tint")
    val receivedLabel = stringResource(R.string.received_date_fmt, compactDateText(lastReceivedAt))
    val donatedLabel = stringResource(R.string.donated_date_fmt, compactDateText(lastDonatedAt))

    Box(
        modifier.widthIn(max = 132.dp).height(18.dp)
            .background(tint.copy(.11f), RoundedCornerShape(9.dp))
            .border(0.75.dp, tint.copy(.30f), RoundedCornerShape(9.dp))
            .clip(RoundedCornerShape(9.dp))
            .clickable { showingReceived = !showingReceived }
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = showingReceived,
                transitionSpec = { (slideInVertically { h -> h } + fadeIn()) togetherWith (slideOutVertically { h -> -h } + fadeOut()) },
                label = "ticker-icon"
            ) { received ->
                Icon(
                    if (received) Icons.Default.CallReceived else Icons.Default.VolunteerActivism,
                    null,
                    tint = tint,
                    modifier = Modifier.size(10.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
            AnimatedContent(
                targetState = showingReceived,
                transitionSpec = { (slideInVertically { h -> h } + fadeIn()) togetherWith (slideOutVertically { h -> -h } + fadeOut()) },
                label = "ticker-text"
            ) { received ->
                Text(
                    if (received) receivedLabel else donatedLabel,
                    color = tint,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun compactDateText(iso: String?): String {
    if (iso.isNullOrBlank()) return stringResource(R.string.not_yet)
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val parsed = try { format.parse(iso) } catch (_: Exception) { null } ?: return stringResource(R.string.not_yet)
    return SimpleDateFormat("dd MMM", Locale.getDefault()).format(parsed)
}

@Composable
private fun ActiveRequestListDialog(
    requests: List<BloodRequest>,
    onDismiss: () -> Unit,
    onOpen: (BloodRequest) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(27.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = 480.dp)
                .shadow(24.dp, shape, ambientColor = BrightRed.copy(.25f), spotColor = DeepGreen.copy(.20f))
                .background(
                    Brush.linearGradient(listOf(Color.White, Color(0xFFFFF4F3), Color(0xFFF0F8ED))),
                    shape
                )
                .border(1.5.dp, Color.White.copy(.96f), shape)
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).background(BrightRed.copy(.12f), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Bloodtype, null, tint = BrightRed, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.active_requests), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Text(stringResource(R.string.matched_waiting_counts_fmt, requests.count { it.status == "MATCHED" }, requests.count { it.status == "PENDING" }), color = Ink.copy(.57f), fontSize = 10.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close") }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                requests.forEach { request ->
                    val matched = request.status == "MATCHED"
                    Row(
                        Modifier.fillMaxWidth()
                            .shadow(6.dp, RoundedCornerShape(17.dp))
                            .background(
                                if (matched) Color(0xFFFFE2DF) else Color(0xFFF4F8F1),
                                RoundedCornerShape(17.dp)
                            )
                            .border(1.dp, Color.White, RoundedCornerShape(17.dp))
                            .clickable { onOpen(request) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(42.dp)
                                .background(if (matched) BrightRed else DeepGreen, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(request.bloodGroup, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(request.hospitalName.ifBlank { stringResource(R.string.hospital_not_specified) }, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(if (matched) R.string.donor_connected else R.string.waiting_for_donor_short), color = if (matched) BrightRed else DeepGreen, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .4.sp)
                            Text(bagsText(request.bagsNeeded), color = Ink.copy(.52f), fontSize = 9.sp)
                        }
                        Icon(Icons.Default.ChevronRight, stringResource(R.string.open_active_requests), tint = if (matched) BrightRed else DeepGreen)
                    }
                }
            }
        }
    }
}
/** "All-time history" view for the total count on the My Blood Requests
 *  card: a premium transaction-history-style table (jewel-tone header
 *  banner, column-labelled rows) mirroring the reference layout, recolored
 *  into the app's own crimson/emerald/ink palette instead of the source
 *  image's violet. */
@Composable
private fun RequestHistoryDialog(
    requests: List<BloodRequest>,
    onDismiss: () -> Unit
) {
    val sorted = requests.sortedByDescending { it.createdAt }
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(27.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                .shadow(26.dp, shape, ambientColor = Ink.copy(.30f), spotColor = BrightRed.copy(.22f))
                .background(Color.White, shape)
                .border(1.5.dp, Color.White.copy(.96f), shape)
        ) {
            val headerShape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp)
            Box(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(Ink, Color(0xFF2B1220), BrightRed.copy(.88f)),
                            Offset.Zero,
                            Offset(900f, 260f)
                        ),
                        headerShape
                    )
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).background(Color.White.copy(.14f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Receipt, null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.requests_history), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = .3.sp)
                        Text(
                            if (sorted.isEmpty()) stringResource(R.string.no_requests_yet) else stringResource(R.string.request_count_all_time_fmt, sorted.size),
                            color = Color.White.copy(.72f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color.White.copy(.85f)) }
                }
            }

            if (sorted.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Bloodtype, null, tint = Ink.copy(.22f), modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.request_history_empty), color = Ink.copy(.55f), fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(stringResource(R.string.requester), Modifier.weight(1.7f), color = Ink.copy(.42f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp)
                        Text(stringResource(R.string.group), Modifier.weight(.8f), color = Ink.copy(.42f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.date), Modifier.weight(1f), color = Ink.copy(.42f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.status), Modifier.weight(1.1f), color = Ink.copy(.42f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp, textAlign = TextAlign.End)
                    }
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.copy(.09f)))
                    Spacer(Modifier.height(4.dp))
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        sorted.forEach { request -> RequestHistoryRow(request) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

private data class HistoryStatusStyle(val label: String, val background: Color, val foreground: Color)

private fun historyStatusStyle(status: String): HistoryStatusStyle = when (status) {
    "MATCHED" -> HistoryStatusStyle("Matched", BrightRed.copy(.13f), BrightRed)
    "COMPLETED" -> HistoryStatusStyle("Fulfilled", DeepGreen.copy(.15f), DeepGreen)
    "PENDING" -> HistoryStatusStyle("Waiting", Color(0xFFF59E0B).copy(.16f), Color(0xFFB4740A))
    "EXPIRED" -> HistoryStatusStyle("Expired", Ink.copy(.10f), Ink.copy(.50f))
    "CANCELLED" -> HistoryStatusStyle("Cancelled", Ink.copy(.10f), Ink.copy(.50f))
    else -> HistoryStatusStyle(status, Ink.copy(.10f), Ink.copy(.50f))
}

@Composable
private fun RequestHistoryRow(request: BloodRequest) {
    val style = historyStatusStyle(request.status)
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0xFFFAFAF9), RoundedCornerShape(15.dp))
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.weight(1.7f), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).background(Brush.linearGradient(listOf(BrightRed, Color(0xFFC70710))), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.LocalHospital, null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                request.hospitalName.ifBlank { request.patientName ?: stringResource(R.string.anonymous_request) },
                color = Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            request.bloodGroup.ifBlank { "--" },
            Modifier.weight(.8f),
            color = Ink.copy(.66f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            historyDateText(request.createdAt),
            Modifier.weight(1f),
            color = Ink.copy(.55f),
            fontSize = 10.sp,
            textAlign = TextAlign.Center
        )
        Box(Modifier.weight(1.1f), contentAlignment = Alignment.CenterEnd) {
            Box(
                Modifier.background(style.background, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(style.label, color = style.foreground, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

private fun historyDateText(createdAt: String): String {
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val parsed = try { format.parse(createdAt) } catch (_: Exception) { null } ?: return "--"
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(parsed)
}

@Composable
private fun ImpactCard(count: Int) {
    val milestone = 5
    val progressCount = if (count > 0 && count % milestone == 0) milestone else count % milestone
    val fraction = progressCount / milestone.toFloat()
    val earned = count >= milestone
    GlassCard(Modifier.fillMaxWidth().height(225.dp)) {
        Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulseLine(38.dp); Spacer(Modifier.width(7.dp))
                Text(stringResource(R.string.your_impact_journey), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                Spacer(Modifier.width(7.dp)); PulseLine(38.dp)
            }
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.22f), contentAlignment = Alignment.Center) {
                    Gauge(fraction, progressCount, milestone)
                }
                Box(Modifier.width(1.dp).height(142.dp).background(Ink.copy(.16f)))
                Column(Modifier.weight(.78f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Trophy(earned)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.champion_donor_badge), textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 18.sp, color = if (earned) Ink else Ink.copy(.48f))
                }
            }
        }
    }
}

@Composable
private fun Gauge(progress: Float, numerator: Int, denominator: Int) {
    val animated by animateFloatAsState(progress, tween(800), label = "impact")
    val displayNumerator = animatedCount(numerator)
    Box(Modifier.size(178.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 13.dp.toPx(); val pad = 15.dp.toPx(); val arc = Size(size.width - pad * 2, size.height - pad * 2)
            drawArc(Color(0xFFD7DED5), 155f, 230f, false, Offset(pad, pad), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(Color(0xFFFF4B4F), BrightRed, Color(0xFFC70710))), 155f, 230f * animated, false, Offset(pad, pad), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(Modifier.offset(y = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$displayNumerator", color = BrightRed, fontSize = 38.sp, fontWeight = FontWeight.Black)
                Text("/$denominator", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
            Text(stringResource(R.string.donations_to_next_milestone), fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Trophy(earned: Boolean) {
    val glowPulse = rememberInfiniteTransition(label = "trophy-glow")
    val glowAlpha by glowPulse.animateFloat(
        initialValue = .25f,
        targetValue = .55f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "trophy-glow-alpha"
    )
    Box(Modifier.size(82.dp), contentAlignment = Alignment.Center) {
        if (earned) {
            Box(
                Modifier.size(96.dp).graphicsLayer { alpha = glowAlpha }
                    .background(Brush.radialGradient(listOf(Color(0xFFFFC069).copy(.65f), Color.Transparent)), CircleShape)
            )
        }
        Box(
            Modifier.size(82.dp).alpha(if (earned) 1f else .52f).shadow(8.dp, RoundedCornerShape(22.dp))
                .background(Color.White.copy(.85f), RoundedCornerShape(22.dp)).border(1.5.dp, Color.White, RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(61.dp).background(Brush.linearGradient(listOf(Color(0xFFFF4242), Color(0xFFDA0912))), RoundedCornerShape(17.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.EmojiEvents, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
    }
}

@Composable
private fun UrgentSection(requests: List<BloodRequest>, loading: Boolean, onRespond: (BloodRequest) -> Unit, onViewAll: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.urgent_requests_near_you), Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1)
            Text(stringResource(R.string.view_all) + "  ›", color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onViewAll))
        }
        when {
            loading -> GlassCard(Modifier.fillMaxWidth().height(112.dp)) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BrightRed, modifier = Modifier.size(28.dp)) } }
            requests.isEmpty() -> GlassCard(Modifier.fillMaxWidth().height(82.dp)) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_active_requests), color = Ink.copy(.58f), fontSize = 14.sp) } }
            else -> RequestCard(requests.first(), onRespond)
        }
    }
}

@Composable
private fun RequestCard(request: BloodRequest, onRespond: (BloodRequest) -> Unit) {
    GlassCard(Modifier.fillMaxWidth().height(142.dp), accent = BrightRed.copy(.25f)) {
        Row(Modifier.fillMaxSize().padding(12.dp)) {
            Box(Modifier.size(68.dp).shadow(7.dp, RoundedCornerShape(16.dp)).background(Color.White.copy(.84f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { DropIcon(43.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row {
                    Text(request.hospitalName, Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Default.MoreVert, null, modifier = Modifier.size(20.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LocationOn, null, tint = BrightRed, modifier = Modifier.size(16.dp))
                    Text(distanceText(request.distanceMeters), fontSize = 12.sp, color = Ink.copy(.75f))
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.urgent), color = BrightRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Spacer(Modifier.width(7.dp))
                    Text(request.bloodGroup, color = BrightRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    Text(bagsText(request.bagsNeeded), color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiniAction(Icons.Default.Timer); Spacer(Modifier.width(8.dp)); MiniAction(Icons.Default.Apartment); Spacer(Modifier.width(8.dp)); MiniAction(Icons.Default.Settings)
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onRespond(request) }, colors = ButtonDefaults.buttonColors(containerColor = BrightRed), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) { Text(stringResource(R.string.respond), fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun BangladeshRequestMap(
    requests: List<BloodRequest>,
    isLoading: Boolean,
    onOpenAllRequests: () -> Unit
) {
    var donorSnapshotBucket by remember {
        mutableStateOf(System.currentTimeMillis() / DONOR_SNAPSHOT_INTERVAL_MS)
    }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            val untilNextSnapshot = DONOR_SNAPSHOT_INTERVAL_MS - (now % DONOR_SNAPSHOT_INTERVAL_MS)
            delay(untilNextSnapshot + 250L)
            donorSnapshotBucket = System.currentTimeMillis() / DONOR_SNAPSHOT_INTERVAL_MS
        }
    }
    val regionalDonors = remember(donorSnapshotBucket) { donorSnapshot(donorSnapshotBucket) }

GlassCard(Modifier.fillMaxWidth().aspectRatio(.82f), corner = 28.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(R.drawable.bd_map),
                contentDescription = stringResource(R.string.map_bangladesh),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(start = 18.dp, top = 52.dp, end = 18.dp, bottom = 10.dp).alpha(.82f)
            )



            regionalDonors.forEach { region ->
                RegionDonorBadge(
                    region = region,
                    modifier = Modifier.offset(
                        x = 18.dp + (maxWidth - 36.dp) * region.x,
                        y = 52.dp + (maxHeight - 64.dp) * region.y
                    )
                )
            }

            RequestOrbitBadge(
                count = requests.size,
                isLoading = isLoading,
                onClick = onOpenAllRequests,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp)
            )

        }
    }
}

@Composable
private fun RequestOrbitBadge(
    count: Int,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasRequests = count > 0
    val transition = rememberInfiniteTransition(label = "request-orbit-glass")
    val waveProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "request-orbit-wave-progress"
    )
    val glowPulse by transition.animateFloat(
        initialValue = .82f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1050, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "request-orbit-glow"
    )
    val sheenProgress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "request-orbit-sheen"
    )
    val accent = if (hasRequests) BrightRed else DeepGreen
    val glassShape = RoundedCornerShape(24.dp)
    val glassBrush = if (hasRequests) {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFFFFF4F5).copy(.94f),
                Color(0xFFFFD5D9).copy(.91f),
                Color(0xFFF89AA4).copy(.76f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFFFFF7F7).copy(.93f),
                Color(0xFFFFE2E4).copy(.88f),
                Color(0xFFF5BCC2).copy(.68f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }

    Box(
        modifier = modifier
            .size(width = 140.dp, height = 116.dp)
            .graphicsLayer {
                scaleX = if (hasRequests) .985f + glowPulse * .015f else 1f
                scaleY = if (hasRequests) .985f + glowPulse * .015f else 1f
            }
            .shadow(
                elevation = 18.dp,
                shape = glassShape,
                ambientColor = accent.copy(.32f),
                spotColor = accent.copy(.42f)
            )
            .background(glassBrush, glassShape)
            .border(1.5.dp, Color.White.copy(.96f), glassShape)
            .clip(glassShape)
            .clickable(enabled = hasRequests && !isLoading, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Colored refraction and white specular bloom create the glass depth.
            drawCircle(
                color = accent.copy(alpha = if (hasRequests) .13f else .08f),
                radius = 55.dp.toPx(),
                center = Offset(size.width * .96f, size.height * .08f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(.72f), Color.White.copy(0f)),
                    center = Offset(size.width * .12f, size.height * .05f),
                    radius = 44.dp.toPx()
                ),
                radius = 44.dp.toPx(),
                center = Offset(size.width * .12f, size.height * .05f)
            )
            drawLine(
                color = Color.White.copy(.72f),
                start = Offset(15.dp.toPx(), 1.5.dp.toPx()),
                end = Offset(size.width - 22.dp.toPx(), 1.5.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (hasRequests) {
                val sheenX = size.width * sheenProgress
                drawLine(
                    color = Color.White.copy(.20f),
                    start = Offset(sheenX - 26.dp.toPx(), size.height),
                    end = Offset(sheenX + 26.dp.toPx(), 0f),
                    strokeWidth = 11.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            val arrowAlpha = if (hasRequests) .88f else .46f
            val strokeWidth = 1.8.dp.toPx()
            fun curvedArrow(start: Offset, control: Offset, end: Offset) {
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    quadraticBezierTo(control.x, control.y, end.x, end.y)
                }
                drawPath(path, accent.copy(arrowAlpha), style = Stroke(strokeWidth, cap = StrokeCap.Round))
                val direction = end - control
                val length = kotlin.math.sqrt(direction.x * direction.x + direction.y * direction.y).coerceAtLeast(1f)
                val ux = direction.x / length
                val uy = direction.y / length
                val arrow = 4.5.dp.toPx()
                val wing = 2.7.dp.toPx()
                drawLine(accent.copy(arrowAlpha), end, Offset(end.x - ux * arrow + uy * wing, end.y - uy * arrow - ux * wing), strokeWidth, StrokeCap.Round)
                drawLine(accent.copy(arrowAlpha), end, Offset(end.x - ux * arrow - uy * wing, end.y - uy * arrow + ux * wing), strokeWidth, StrokeCap.Round)
            }

            curvedArrow(Offset(size.width * .15f, size.height * .39f), Offset(size.width * .16f, size.height * .27f), Offset(size.width * .34f, size.height * .24f))
            curvedArrow(Offset(size.width * .84f, size.height * .62f), Offset(size.width * .82f, size.height * .80f), Offset(size.width * .64f, size.height * .82f))
            curvedArrow(Offset(size.width * .68f, size.height * .24f), Offset(size.width * .84f, size.height * .27f), Offset(size.width * .85f, size.height * .39f))

            if (hasRequests && !isLoading) {
                listOf(waveProgress, (waveProgress + .5f) % 1f).forEach { progress ->
                    drawCircle(
                        color = BrightRed.copy(alpha = (1f - progress) * .30f),
                        radius = 17.dp.toPx() + progress * 13.dp.toPx(),
                        style = Stroke(width = (1.8f - progress * .6f).dp.toPx())
                    )
                }
            }
        }

        Text(
            stringResource(if (hasRequests) R.string.urgent else R.string.no_short),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)
                .background(accent.copy(if (hasRequests) .11f else .08f), RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            color = accent,
            fontWeight = FontWeight.Black,
            fontSize = 8.sp,
            letterSpacing = .25.sp
        )
        Text(stringResource(R.string.stat_requests), Modifier.align(Alignment.TopCenter).padding(top = 5.dp).background(Color.White.copy(.26f), RoundedCornerShape(5.dp)).padding(horizontal = 3.dp, vertical = 1.dp), Ink.copy(.86f), fontWeight = FontWeight.Black, fontSize = 7.5.sp, letterSpacing = 0.sp)
        Text(stringResource(R.string.near), Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), Ink.copy(.75f), fontWeight = FontWeight.Black, fontSize = 9.sp, letterSpacing = .6.sp)
        Text(stringResource(R.string.you), Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp), Ink.copy(.62f), fontWeight = FontWeight.Black, fontSize = 9.sp, letterSpacing = .6.sp)

        if (isLoading) {
            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(29.dp))
        } else {
            Box(
                Modifier.size(35.dp)
                    .shadow(14.dp, CircleShape, ambientColor = accent.copy(.42f), spotColor = accent.copy(.58f))
                    .background(
                        if (hasRequests) Brush.radialGradient(listOf(Color(0xFFFF858A), BrightRed, Color(0xFFA9000D)))
                        else Brush.radialGradient(listOf(Color(0xFFFFF8F8), Color(0xFFF6D3D6), Color(0xFFE8A5AC))),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Small highlight makes the center read as an embossed glass button.
                Box(
                    Modifier.align(Alignment.TopStart).offset(7.dp, 6.dp).size(7.dp, 3.dp)
                        .background(Color.White.copy(if (hasRequests) .52f else .75f), CircleShape)
                )
                Text(
                    count.toString(),
                    color = if (hasRequests) Color.White else DeepGreen,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(shadow = Shadow(if (hasRequests) Color(0xFF72000A) else DeepGreen.copy(.28f), Offset(0f, 2.2f), 3.5f))
                )
            }
        }
    }
}
@Composable
private fun RegionDonorBadge(region: RegionDonorTestData, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.shadow(5.dp, RoundedCornerShape(9.dp))
            .background(Color.White.copy(.91f), RoundedCornerShape(9.dp))
            .border(1.dp, DeepGreen.copy(.22f), RoundedCornerShape(9.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(region.regionRes), color = DeepGreen, fontSize = 7.sp, fontWeight = FontWeight.Black, letterSpacing = .45.sp, maxLines = 1)
        Text(stringResource(R.string.region_donors_fmt, region.donors), color = Ink, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
private fun RequestMapMarker(
    request: BloodRequest,
    scale: Float,
    alpha: Float,
    labelOnLeft: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier.clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        if (labelOnLeft) { MarkerLabel(request.hospitalName); Spacer(Modifier.width(5.dp)) }
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(18.dp).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }.background(BrightRed.copy(.32f), CircleShape)
            )
            Box(Modifier.size(10.dp).background(BrightRed, CircleShape).border(2.dp, Color.White, CircleShape))
        }
        if (!labelOnLeft) { Spacer(Modifier.width(5.dp)); MarkerLabel(request.hospitalName) }
    }
}

@Composable
private fun MarkerLabel(locationName: String) {
    Text(
        locationName.ifBlank { stringResource(R.string.unknown_location) },
        modifier = Modifier.widthIn(max = 112.dp).background(Color.White.copy(.88f), RoundedCornerShape(10.dp))
            .border(1.dp, Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
        color = Ink,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun BoxScope.RequestGlassOverlay(
    requests: List<BloodRequest>,
    onDismiss: () -> Unit,
    onRespond: (BloodRequest) -> Unit,
    onViewProof: (BloodRequest) -> Unit
) {
    Box(
        Modifier.matchParentSize().background(Color(0xFF16351F).copy(.22f)).clickable(onClick = onDismiss).padding(13.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 360.dp).shadow(18.dp, RoundedCornerShape(25.dp))
                .background(Color.White.copy(.91f), RoundedCornerShape(25.dp))
                .border(1.5.dp, Color.White, RoundedCornerShape(25.dp)).padding(14.dp).clickable {},
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.urgent_requests_near_you), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    Text(stringResource(R.string.active_requests_count_fmt, requests.size), color = DeepGreen, fontSize = 12.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.close_request_list)) }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 270.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                requests.forEach { request -> OverlayRequestRow(request, onRespond, onViewProof) }
            }
        }
    }
}

@Composable
private fun OverlayRequestRow(request: BloodRequest, onRespond: (BloodRequest) -> Unit, onViewProof: (BloodRequest) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFFF4FBF1).copy(.92f), RoundedCornerShape(16.dp))
            .border(1.dp, LineGreen.copy(.45f), RoundedCornerShape(16.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(42.dp).background(BrightRed.copy(.10f), CircleShape), contentAlignment = Alignment.Center) {
            Text(request.bloodGroup, color = BrightRed, fontWeight = FontWeight.Black, fontSize = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(request.hospitalName, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${distanceText(request.distanceMeters)} · ${bagsText(request.bagsNeeded)}", color = Ink.copy(.68f), fontSize = 11.sp)
        }
        IconButton(
            onClick = { if (request.hasRequisitionProof) onViewProof(request) },
            enabled = request.hasRequisitionProof,
            modifier = Modifier.size(38.dp).background(
                if (request.hasRequisitionProof) DeepGreen.copy(.14f) else Ink.copy(.05f),
                CircleShape
            )
        ) {
            Icon(
                Icons.Default.Description,
                contentDescription = stringResource(if (request.hasRequisitionProof) R.string.view_hospital_form else R.string.no_hospital_form),
                tint = if (request.hasRequisitionProof) DeepGreen else Ink.copy(.28f),
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = { onRespond(request) },
            colors = ButtonDefaults.buttonColors(containerColor = BrightRed),
            shape = RoundedCornerShape(11.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
        ) { Text(stringResource(R.string.respond), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun CommunityPulse() {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.community_pulse_fmt, stringResource(R.string.region_dhaka)), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Stat(Icons.Default.WaterDrop, BrightRed, "12", stringResource(R.string.stat_requests), Modifier.weight(1f))
            Stat(Icons.Default.Groups, DeepGreen, "8", stringResource(R.string.stat_donors), Modifier.weight(1f))
            Stat(Icons.Default.Apartment, DeepGreen, "5", stringResource(R.string.stat_hospitals), Modifier.weight(1f))
            Stat(Icons.Default.Favorite, BrightRed, "23", stringResource(R.string.stat_lives_saved), Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, tint: Color, value: String, label: String, modifier: Modifier) {
    val target = value.toIntOrNull()
    val displayValue = if (target != null) "${animatedCount(target)}" else value
    GlassCard(modifier.height(88.dp), corner = 18.dp) {
        Column(Modifier.fillMaxSize().padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(25.dp))
            Text(displayValue, fontWeight = FontWeight.Black, fontSize = 19.sp)
            Text(label, fontSize = 9.sp, maxLines = 1)
        }
    }
}

@Composable
private fun FindCentersCard(onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().height(65.dp), onClick = onClick) {
        Row(Modifier.fillMaxSize().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.LocationOn, null, tint = BrightRed, modifier = Modifier.size(35.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.find_blood_banks_title), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1)
                Text(stringResource(R.string.find_blood_banks_subtitle), color = Ink.copy(.68f), fontSize = 11.sp)
            }
            Box(Modifier.size(37.dp).background(Color.White.copy(.7f), CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Default.ChevronRight, null, tint = DeepGreen) }
        }
    }
}

/** Single floating quick-request entry point -- the bottom pill nav (Home/
 *  Map/Pulse/Profile) was removed since it duplicated the top-right profile
 *  menu and the burger/Map/Pulse items had no distinct destinations of their
 *  own yet. This is now the only bottom-anchored control, wired to the same
 *  Create Request flow the old dock's center button used. */
@Composable
private fun QuickRequestFab(onQuickRequest: () -> Unit, modifier: Modifier = Modifier) {
    val glowPulse = rememberInfiniteTransition(label = "fab-glow")
    val glowScale by glowPulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "fab-glow-scale"
    )
    val glowAlpha by glowPulse.animateFloat(
        initialValue = .32f,
        targetValue = .62f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "fab-glow-alpha"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) .92f else 1f, tween(120), label = "fab-press")

    Box(modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(96.dp)
                .graphicsLayer { scaleX = glowScale; scaleY = glowScale; alpha = glowAlpha }
                .background(Brush.radialGradient(listOf(BrightRed.copy(.55f), Color.Transparent)), CircleShape)
        )
        Box(
            Modifier.size(74.dp)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .shadow(14.dp, CircleShape, ambientColor = BrightRed.copy(.4f), spotColor = BrightRed.copy(.5f))
                .background(Brush.radialGradient(listOf(Color(0xFFFF6B62), BrightRed, Color(0xFFA8000C))), CircleShape)
                .border(1.dp, Color.White.copy(.55f), CircleShape)
                .clickable(interactionSource = interactionSource, indication = null, onClick = onQuickRequest),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.matchParentSize().clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color.White.copy(.4f), Color.Transparent, Color.Transparent), Offset(0f, 0f), Offset(55f, 150f)))
            )
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_blood_request), tint = Color.White, modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
private fun GlassIcon(icon: ImageVector, onClick: () -> Unit, size: Dp) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .94f else 1f,
        animationSpec = tween(140, easing = FastOutSlowInEasing),
        label = "header-glass-icon-scale"
    )
    val shape = RoundedCornerShape(15.dp)

    Box(
        modifier = Modifier.size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(
                elevation = 11.dp,
                shape = shape,
                ambientColor = DeepGreen.copy(.28f),
                spotColor = DeepGreen.copy(.38f)
            )
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(.94f),
                        Color(0xFFDDF3DE).copy(.90f),
                        Color(0xFF9FD5A5).copy(.76f)
                    ),
                    start = Offset.Zero,
                    end = Offset.Infinite
                ),
                shape
            )
            .border(1.25.dp, Color.White.copy(.96f), shape)
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.58f), Color.Transparent, Color.Transparent),
                        start = Offset.Zero,
                        end = Offset(size.value * 1.5f, size.value * 1.5f)
                    )
                )
        )
        Box(
            Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 5.dp)
                .size(width = size * .34f, height = 3.dp)
                .background(Color.White.copy(.74f), CircleShape)
        )
        Icon(
            icon,
            contentDescription = null,
            tint = Color(0xFF176B3A),
            modifier = Modifier.size(size * .53f)
        )
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    accent: Color = LineGreen.copy(.35f),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) .982f else 1f, tween(150), label = "card-press")
    val pressDepth by animateFloatAsState(if (pressed) 2.5f else 0f, tween(150), label = "card-depth")
    val click = if (onClick != null) {
        Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    } else Modifier

    Box(
        modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                translationY = pressDepth.dp.toPx()
            }
            .shadow(23.dp, shape, clip = false, ambientColor = DeepGreen.copy(.24f), spotColor = Color(0xFF0C4F32).copy(.28f))
            .shadow(7.dp, shape, clip = false, ambientColor = Color.White.copy(.8f), spotColor = accent.copy(.22f))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF),
                        Color(0xFFF9FFF6),
                        Color(0xFFEAF6E6),
                        accent.copy(alpha = .16f)
                    ),
                    start = Offset.Zero,
                    end = Offset(900f, 1200f)
                ),
                shape
            )
            .border(
                1.5.dp,
                Brush.linearGradient(
                    listOf(Color.White, Color.White.copy(.72f), accent.copy(.52f), DeepGreen.copy(.20f)),
                    Offset.Zero,
                    Offset(650f, 900f)
                ),
                shape
            )
            .then(click)
    ) {
        // Top-left specular sheen gives the surface its polished, convex edge.
        Box(
            Modifier.matchParentSize().clip(shape).background(
                Brush.linearGradient(
                    listOf(Color.White.copy(.72f), Color.White.copy(.22f), Color.Transparent),
                    Offset(0f, 0f),
                    Offset(250f, 360f)
                )
            )
        )
        // A restrained reflected brand tint grounds the lower edge like a soft bevel.
        Box(
            Modifier.matchParentSize().clip(shape).background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Transparent, accent.copy(alpha = .13f))
                )
            )
        )
        Box(
            Modifier.matchParentSize().padding(1.dp).border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(.86f), Color.Transparent, DeepGreen.copy(.10f))),
                shape
            )
        )
        content()
    }
}

@Composable
private fun MiniAction(icon: ImageVector) {
    Box(Modifier.size(31.dp).background(Color.White.copy(.72f), RoundedCornerShape(9.dp)).border(1.dp, Color.White, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = DeepGreen, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun PulseLine(width: Dp) {
    Canvas(Modifier.width(width).height(14.dp)) {
        val y = size.height / 2
        val p = Path().apply { moveTo(0f, y); lineTo(size.width * .32f, y); lineTo(size.width * .42f, y - size.height * .32f); lineTo(size.width * .52f, y + size.height * .32f); lineTo(size.width * .62f, y); lineTo(size.width, y) }
        drawPath(p, LineGreen, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun DropIcon(iconSize: Dp) {
    Canvas(Modifier.size(iconSize)) {
        val p = Path().apply {
            moveTo(size.width / 2, 0f)
            cubicTo(size.width * .18f, size.height * .38f, size.width * .12f, size.height * .68f, size.width / 2, size.height)
            cubicTo(size.width * .88f, size.height * .68f, size.width * .82f, size.height * .38f, size.width / 2, 0f)
            close()
        }
        drawPath(p, Brush.linearGradient(listOf(Color(0xFFFF5757), BrightRed, Color(0xFFB60009))))
        drawCircle(Color.White.copy(.55f), size.minDimension * .08f, Offset(size.width * .38f, size.height * .34f))
    }
}

@Composable
private fun MapWatermark(modifier: Modifier) {
    Canvas(modifier.alpha(.24f)) {
        fun bangladeshPath(dx: Float = 0f, dy: Float = 0f) = Path().apply {
            moveTo(size.width * .37f + dx, size.height * .035f + dy)
            cubicTo(size.width * .31f + dx, size.height * .08f + dy, size.width * .29f + dx, size.height * .13f + dy, size.width * .25f + dx, size.height * .17f + dy)
            lineTo(size.width * .29f + dx, size.height * .245f + dy)
            lineTo(size.width * .23f + dx, size.height * .31f + dy)
            lineTo(size.width * .28f + dx, size.height * .39f + dy)
            lineTo(size.width * .24f + dx, size.height * .47f + dy)
            cubicTo(size.width * .30f + dx, size.height * .54f + dy, size.width * .27f + dx, size.height * .62f + dy, size.width * .33f + dx, size.height * .67f + dy)
            lineTo(size.width * .37f + dx, size.height * .79f + dy)
            lineTo(size.width * .43f + dx, size.height * .965f + dy)
            lineTo(size.width * .48f + dx, size.height * .82f + dy)
            lineTo(size.width * .51f + dx, size.height * .69f + dy)
            lineTo(size.width * .58f + dx, size.height * .61f + dy)
            lineTo(size.width * .55f + dx, size.height * .53f + dy)
            lineTo(size.width * .67f + dx, size.height * .47f + dy)
            lineTo(size.width * .74f + dx, size.height * .36f + dy)
            lineTo(size.width * .67f + dx, size.height * .30f + dy)
            lineTo(size.width * .58f + dx, size.height * .25f + dy)
            lineTo(size.width * .54f + dx, size.height * .16f + dy)
            lineTo(size.width * .46f + dx, size.height * .13f + dy)
            close()
        }

        drawPath(bangladeshPath(14.dp.toPx(), 18.dp.toPx()), Color(0xFF5F845B).copy(.12f))
        drawPath(bangladeshPath(8.dp.toPx(), 10.dp.toPx()), Color(0xFF769D70).copy(.18f))
        val country = bangladeshPath()
        drawPath(
            country,
            Brush.linearGradient(
                listOf(Color(0xFFD8EBD1), Color(0xFF9FC796), Color(0xFF6FA369)),
                Offset(size.width * .2f, 0f),
                Offset(size.width * .75f, size.height)
            )
        )
        drawPath(country, Color.White.copy(.68f), style = Stroke(3.dp.toPx()))
        drawPath(country, Color(0xFF557D50).copy(.75f), style = Stroke(1.2.dp.toPx()))

        repeat(7) { index ->
            val y = size.height * (.19f + index * .09f)
            val contour = Path().apply {
                moveTo(size.width * .29f, y)
                cubicTo(size.width * .38f, y - size.height * .025f, size.width * .50f, y + size.height * .025f, size.width * .66f, y)
            }
            drawPath(
                contour,
                if (index % 2 == 0) Color.White.copy(.34f) else Color(0xFF52794D).copy(.22f),
                style = Stroke(1.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val markerCenter = Offset(size.width * .43f, size.height * .39f)
        drawCircle(Color(0xFFFF5B52).copy(.10f), size.minDimension * .18f, markerCenter)
        drawCircle(Color(0xFFFF554C).copy(.28f), size.minDimension * .115f, markerCenter)
        drawCircle(Color.White.copy(.28f), size.minDimension * .03f, markerCenter)
    }
}
@Composable
private fun distanceText(meters: Double?): String = meters?.let {
    stringResource(R.string.distance_km_fmt, it / 1000.0)
} ?: stringResource(R.string.distance_unknown)

@Composable
private fun bagsText(bags: Int): String = if (bags == 1) {
    stringResource(R.string.need_one_bag)
} else {
    stringResource(R.string.need_bags_fmt, bags)
}

private fun postedAgoText(createdAt: String): String {
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val created = try { format.parse(createdAt)?.time } catch (_: Exception) { null } ?: return ""
    val minutes = (System.currentTimeMillis() - created) / 60000
    return when { minutes < 1 -> "Just now"; minutes < 60 -> "${minutes}m ago"; else -> "${minutes / 60}h ago" }
}
