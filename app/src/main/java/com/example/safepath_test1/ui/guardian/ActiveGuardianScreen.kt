package com.example.safepath_test1.ui.guardian

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.safepath_test1.InternalNotificationActivity
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.accountErrorMessage
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.ui.map.JourneyHistoryColor
import com.example.safepath_test1.ui.map.JourneyRouteColor
import com.example.safepath_test1.ui.map.SafePathKakaoMapView
import com.example.safepath_test1.ui.theme.*
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ActiveGuardianSession(
    val id: String,
    val userId: Long,
    val name: String,
    val startedAt: String,
    val canViewStatus: Boolean,
    val locationStatus: String? = null,
    val riskStatus: String? = null,
) {
    val status: String? get() = if (canViewStatus) riskStatus ?: locationStatus else null
}

@Composable
fun ActiveGuardianScreen(
    modifier: Modifier = Modifier,
    viewerLocation: GeoPoint? = null,
    visible: Boolean = true,
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var revision by remember { mutableIntStateOf(0) }
    var rows by remember(uid) { mutableStateOf<List<ActiveGuardianSession>>(emptyList()) }
    var error by remember(uid) { mutableStateOf<String?>(null) }
    var loading by remember(uid) { mutableStateOf(true) }
    var selectedId by remember(uid) { mutableStateOf<String?>(null) }
    val target by com.example.safepath_test1.api.NotificationNavigation.openProtection.collectAsState()
    var notice by remember(uid) { mutableStateOf<String?>(null) }
    val liveLocations = remember(uid) { mutableStateMapOf<String, GuardianLocation>() }
    val liveTrails = remember(uid) { mutableStateMapOf<String, String>() }
    val liveConnections = remember(uid) { mutableStateMapOf<String, String>() }
    val liveRoutes = remember(uid) { mutableStateMapOf<String, com.example.safepath_test1.api.SelectedRouteBody?>() }

    LaunchedEffect(uid, revision, target, lifecycleOwner) {
        if (uid == null) {
            loading = false
            return@LaunchedEffect
        }
        // Only show blocking loading panel on initial load, not on 15s background refreshes.
        if (rows.isEmpty()) loading = true
        try {
            val api = BackendRepository(context)
            val me = AccountRepository(context).profile()
            val registrations = api.guardians().filter {
                it.guardianId == me.userId && it.status == "ACCEPTED" && it.canViewLocation
            }
            val active = registrations.mapNotNull { registration ->
                val session = runCatching { api.activeSession(registration.userId) }.getOrNull()
                session?.let {
                    ActiveGuardianSession(it.id, registration.userId, registration.userName, it.startedAt, registration.canViewStatus)
                }
            }
            check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
            val selectedSessions = SelectedGuardianSessions(context, uid)
            active.forEach { selectedSessions.record(it.userId, it.id) }
            target?.let { alert ->
                val sender = registrations.firstOrNull { it.userId == alert.userId }
                selectedId = when {
                    alert.type == "SESSION_ENDED" -> null
                    alert.sessionId != null -> active.firstOrNull { it.id == alert.sessionId }?.id
                    sender != null -> active.firstOrNull { it.userId == sender.userId }?.id
                    else -> null
                }
                notice = when {
                    selectedId != null -> null
                    alert.type == "SOS" -> {
                        val cachedSos = context.getSharedPreferences("guardian_sos", Context.MODE_PRIVATE).getString(uid, null)
                        val senderLabel = sender?.userName?.let { "${it}님의 " } ?: ""
                        cachedSos ?: "${senderLabel}긴급 SOS 알림이 도착했습니다. 현재 진행 중인 귀가 세션이 없어 직접 연락해 확인해 주세요."
                    }
                    alert.type == "SESSION_ENDED" -> null
                    else -> "이 알림에 해당하는 진행 중인 귀가를 확인할 수 없습니다."
                }
                com.example.safepath_test1.api.NotificationNavigation.consume(alert)
            }
            val previousRows = rows.associateBy { it.id }
            rows = active.distinctBy { it.id }.map { row ->
                val previous = previousRows[row.id]?.takeIf { row.canViewStatus && it.canViewStatus }
                row.copy(locationStatus = previous?.locationStatus, riskStatus = previous?.riskStatus)
            }.sortedGuardianSessions()
            if (selectedId != null && rows.none { it.id == selectedId }) selectedId = null
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Preserve existing rows & active tracking on transient network failure.
            error = accountErrorMessage(e)
        } finally {
            loading = false
        }
    }

    var live by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(true) }

    // Pause periodic polling when the app is backgrounded (FCM handles background alerts).
    LaunchedEffect(uid, lifecycleOwner) {
        if (uid == null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(15_000)
                revision++
            }
        }
    }

    fun updateRow(id: String, transform: (ActiveGuardianSession) -> ActiveGuardianSession) {
        val previous = rows.firstOrNull { it.id == id && it.canViewStatus } ?: return
        val updated = transform(previous)
        rows = rows.map { if (it.id == id) updated else it }.sortedGuardianSessions()
        if (previous.status != updated.status) {
            val duration = when (updated.status) { "EMERGENCY" -> 900L; "RISK_SUSPECTED" -> 250L; else -> 0L }
            if (duration > 0) {
                guardianJourneyAlert(
                    context,
                    id,
                    "${previous.name}님의 귀가 상태가 ${if (updated.status == "EMERGENCY") "위험" else "위험 의심"}으로 변경됐어요.",
                )
                vibrateAlert(context, duration)
            }
        }
    }

    val statusSessions = rows.filter { it.canViewStatus }.associate { it.id to it.userId }
    LaunchedEffect(uid, statusSessions, lifecycleOwner) {
        if (uid == null || statusSessions.isEmpty()) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val api = BackendRepository(context)
            kotlinx.coroutines.coroutineScope {
                statusSessions.forEach { (id, userId) ->
                    launch {
                        while (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                            try {
                                val events = api.riskEvents(userId, id).filter { it.sessionId == id && it.userId == userId }
                                val status = when {
                                    events.any { it.status == "CONFIRMED" } -> "EMERGENCY"
                                    events.any { it.status == "PENDING" } -> "RISK_SUSPECTED"
                                    events.any { it.status == "DISMISSED" } -> "SAFE"
                                    else -> null
                                }
                                if (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                    updateRow(id) { it.copy(riskStatus = status) }
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: retrofit2.HttpException) {
                                if (error.code() in listOf(403, 404, 410)) {
                                    updateRow(id) { it.copy(riskStatus = null, locationStatus = null) }
                                }
                            } catch (error: Exception) {
                                android.util.Log.w("ActiveGuardianScreen", "Could not refresh journey risk status", error)
                            }
                            delay(5_000)
                        }
                    }
                }
            }
        }
    }

    val sessionIds = rows.filter { live }.map { it.id }.sorted()
    LaunchedEffect(uid, sessionIds, lifecycleOwner) {
        if (uid == null || sessionIds.isEmpty()) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            kotlinx.coroutines.coroutineScope {
                sessionIds.forEach { id ->
                    launch {
                        val backend = BackendRepository(context)
                        val archive = runCatching { GuardianRouteArchive(context, uid, id) }.getOrNull()
                        val initialTravelled = archive?.read(planned = false).orEmpty()
                        val travelled = ArrayDeque(initialTravelled)
                        val trail = com.example.safepath_test1.ui.home.JourneyTrail()
                        if (travelled.size >= 2) {
                            archivedRouteLine(travelled.toList())?.let { liveTrails[id] = it }
                        }
                        var lastCapturedAt = Long.MIN_VALUE
                        var unsavedPoints = 0
                        var lastArchiveSaveMs = 0L
                        val routeRefresh = launch {
                            while (true) {
                                try {
                                    val route = backend.monitoringRoute(id)
                                    if (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                        liveRoutes[id] = route
                                        if (route != null) {
                                            archive?.save(route.coordinates.map { GeoPoint(it.latitude, it.longitude) }, planned = true)
                                        }
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    android.util.Log.w("ActiveGuardianScreen", "Could not archive planned route", error)
                                }
                                delay(10_000)
                            }
                        }
                        var attemptCount = 0
                        try {
                            while (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                try {
                                    liveConnections[id] = "연결 중"
                                    val channel = backend.monitoringChannel(id).channelId
                                    val forceRefresh = attemptCount > 0
                                    attemptCount++
                                    guardianLocations(context, uid, channel, forceRefreshToken = forceRefresh).collect { update ->
                                        if (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                            attemptCount = 0
                                            liveConnections[id] = "위치 수신 중"
                                            updateRow(id) { it.copy(locationStatus = update.status) }
                                            val point = GeoPoint(update.latitude, update.longitude)
                                            if (trail.append(point, update.capturedAt)) {
                                                liveLocations[id] = update
                                                trail.line()?.let { liveTrails[id] = it }
                                            } else if (liveLocations[id] == null) {
                                                liveLocations[id] = update
                                            }
                                            if (update.capturedAt > lastCapturedAt) {
                                                lastCapturedAt = update.capturedAt
                                                if (travelled.lastOrNull() != point) {
                                                    travelled.addLast(point)
                                                    if (travelled.size > 10_000) travelled.removeFirst()
                                                    unsavedPoints++
                                                    val nowMs = android.os.SystemClock.elapsedRealtime()
                                                    if (unsavedPoints >= 4 || nowMs - lastArchiveSaveMs >= 20_000L) {
                                                        unsavedPoints = 0
                                                        lastArchiveSaveMs = nowMs
                                                        try {
                                                            archive?.save(travelled.toList(), planned = false)
                                                        } catch (error: CancellationException) {
                                                            throw error
                                                        } catch (error: Exception) {
                                                            android.util.Log.w("ActiveGuardianScreen", "Could not archive travelled route", error)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    liveConnections[id] = "연결이 끊겼어요. 다시 연결 중"
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: retrofit2.HttpException) {
                                    if (e.code() in listOf(403, 404, 410)) {
                                        rows = rows.filterNot { it.id == id }
                                        if (selectedId == id) selectedId = null
                                        return@launch
                                    }
                                    liveConnections[id] = "연결할 수 없어요. 다시 연결 중"
                                } catch (_: Exception) {
                                    liveConnections[id] = "연결할 수 없어요. 다시 연결 중"
                                    rows = rows.map { if (it.id == id) it.copy(locationStatus = null) else it }.sortedGuardianSessions()
                                }
                                rows = rows.map { if (it.id == id) it.copy(locationStatus = null) else it }.sortedGuardianSessions()
                                delay(5_000)
                            }
                        } finally {
                            if (unsavedPoints > 0 && archive != null) {
                                runCatching { archive.save(travelled.toList(), planned = false) }
                            }
                            routeRefresh.cancel()
                        }
                    }
                }
            }
        }
    }

    // Do not render hidden MapView / BackHandler when on another tab.
    if (!visible) return

    val selected = rows.firstOrNull { it.id == selectedId }
    if (selected != null) {
        BackHandler { selectedId = null }
        Box(modifier.fillMaxSize()) {
            ActiveGuardianDetail(
                session = selected,
                viewerLocation = viewerLocation,
                live = live,
                setLive = { live = it },
                liveLocation = if (live) liveLocations[selected.id] else null,
                liveTrail = if (live) liveTrails[selected.id] else null,
                liveConnection = if (live) liveConnections[selected.id] ?: "연결 중" else "실시간 위치 꺼짐",
                cachedRoute = liveRoutes[selected.id],
                onBack = { selectedId = null },
                modifier = Modifier.fillMaxSize(),
            )
            GuardianBackButton(onBack = { selectedId = null }, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp))
        }
        return
    }
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("보호", style = MaterialTheme.typography.headlineLarge, color = TextMain)
                    Text("소중한 사람의 귀가를 함께 확인해요", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                }
                IconButton(onClick = { notice = null; revision++ }, enabled = !loading) {
                    Icon(Icons.Default.Refresh, "새로고침", tint = SafeBlue)
                }
            }
            Surface(color = SafeBlue, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Shield, null, tint = Color.White, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("보호 중인 귀가", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (loading && rows.isEmpty()) "확인 중" else "${rows.size}명",
                            color = Color.White,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            notice?.let { message ->
                Surface(color = Color(0xFFFFF1F2), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, color = DangerRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { notice = null }) {
                            Icon(Icons.Default.Close, contentDescription = "알림 닫기", tint = DangerRed)
                        }
                    }
                }
            }
            if (error != null && rows.isNotEmpty()) {
                Surface(color = Color(0xFFFFFBEB), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("갱신 실패: $error", color = TextMain, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { revision++ }) { Text("다시 시도") }
                    }
                }
            }
            Text("진행 중인 귀가", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextMain)
            when {
                loading && rows.isEmpty() -> GuardianStatePanel("귀가 정보를 확인하고 있어요", "잠시만 기다려 주세요.")
                error != null && rows.isEmpty() -> {
                    GuardianStatePanel("정보를 불러오지 못했어요", error!!)
                    TextButton(onClick = { revision++ }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("다시 시도") }
                }
                uid == null -> GuardianStatePanel("로그인이 필요해요", "로그인 후 보호 중인 귀가를 확인할 수 있어요.")
                rows.isEmpty() -> GuardianStatePanel("현재 보호 중인 귀가가 없어요", "보호자로 선택된 귀가가 시작되면 이곳에서 확인할 수 있어요.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rows, key = { it.id }) { row ->
                        Surface(
                            onClick = { notice = null; selectedId = row.id },
                            color = Color.White,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(row.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextMain)
                                    Surface(color = FieldBg, shape = RoundedCornerShape(50)) {
                                        Text(guardianStatusLabel(row.status), modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = guardianColor(row.status), style = MaterialTheme.typography.labelSmall)
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                                }
                                Text("귀가 진행 중", color = SafeBlue, style = MaterialTheme.typography.bodySmall)
                                HorizontalDivider(color = AppBorder)
                                Text("시작 ${guardianStartTime(row.startedAt)}", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                                Text("탭하여 귀가 정보를 확인하세요", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        GuardianBackButton(onBack = onBack, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp))
    }
}

@Composable
private fun GuardianBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    FloatingActionButton(onClick = onBack, modifier = modifier.size(56.dp), shape = CircleShape, containerColor = SafeBlue, contentColor = Color.White) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
    }
}

@Composable
private fun ActiveGuardianDetail(
    session: ActiveGuardianSession,
    viewerLocation: GeoPoint?,
    live: Boolean,
    setLive: (Boolean) -> Unit,
    liveLocation: GuardianLocation?,
    liveTrail: String?,
    liveConnection: String,
    cachedRoute: com.example.safepath_test1.api.SelectedRouteBody?,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var route by remember(session.id, uid) { mutableStateOf(cachedRoute) }
    var error by remember(session.id, uid) { mutableStateOf<String?>(null) }
    var loading by remember(session.id, uid) { mutableStateOf(cachedRoute == null) }
    var revision by remember(session.id, uid) { mutableIntStateOf(0) }
    var recenterToken by remember(session.id, uid) { mutableIntStateOf(0) }

    LaunchedEffect(cachedRoute) {
        if (cachedRoute != null) {
            route = cachedRoute
            loading = false
            error = null
        }
    }

    LaunchedEffect(session.id, uid, revision) {
        if (route != null && revision == 0) return@LaunchedEffect
        error = null
        if (route == null) loading = true
        try {
            val result = BackendRepository(context).monitoringRoute(session.id)
            check(uid != null && FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
            route = result
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = accountErrorMessage(e)
        } finally {
            loading = false
        }
    }

    val current = liveLocation?.let { GeoPoint(it.latitude, it.longitude) }
    val points = route?.coordinates?.map { GeoPoint(it.latitude, it.longitude) }.orEmpty()
    fun line(values: List<GeoPoint>): String? {
        if (values.size < 2) return null
        val coordinates = org.json.JSONArray()
        values.forEach { coordinates.put(org.json.JSONArray().put(it.longitude).put(it.latitude)) }
        return org.json.JSONObject().put("type", "LineString").put("coordinates", coordinates).toString()
    }
    val planned = remember(points) { line(points) }
    val safety = session.status
    val status = when (safety) {
        "SAFE" -> "안전"
        "RISK_SUSPECTED" -> "위험 의심"
        "EMERGENCY" -> "위험상황"
        else -> "상태 미확인"
    }
    Box(modifier.fillMaxSize()) {
        if (viewerLocation != null || current != null || points.isNotEmpty()) SafePathKakaoMapView(
            currentLocation = current,
            hasLocationPermission = true,
            recenterToken = recenterToken,
            followPosition = true,
            originPoint = points.firstOrNull(),
            viewerLocation = viewerLocation,
            destinationPoint = points.lastOrNull(),
            currentMarkerColor = when (safety) {
                "RISK_SUSPECTED" -> "#F59E0B"
                "EMERGENCY" -> "#DC2626"
                else -> JourneyRouteColor
            },
            routeLineGeoJson = planned,
            travelledRouteGeoJson = liveTrail,
            showSafetyFacilities = false,
            modifier = Modifier.fillMaxSize(),
        )
        Surface(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp), color = Color.White, shape = RoundedCornerShape(18.dp), shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                Column(Modifier.weight(1f)) {
                    Text(session.name, fontWeight = FontWeight.Bold, color = TextMain)
                    Text(
                        liveLocation?.let {
                            "위치 갱신 " + java.text.SimpleDateFormat("M월 d일 a h:mm:ss", java.util.Locale.KOREA).format(java.util.Date(it.capturedAt))
                        } ?: "위치 수신 대기 중",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(status, color = guardianColor(safety), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (current != null) {
            FloatingActionButton(
                onClick = { recenterToken++ },
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 92.dp, end = 16.dp).size(48.dp),
                shape = CircleShape,
                containerColor = Color.White,
                contentColor = SafeBlue,
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "실시간 위치로 이동")
            }
        }
        Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), shadowElevation = 4.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("실시간 위치", Modifier.weight(1f))
                    Switch(checked = live, onCheckedChange = setLive)
                }
                Text("출발지: " + (points.firstOrNull()?.let { "%.5f, %.5f".format(it.latitude, it.longitude) } ?: "정보 없음"), style = MaterialTheme.typography.bodyMedium)
                Text("목적지: " + (route?.destinationName?.takeIf { it.isNotBlank() } ?: "정보 없음"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (planned != null) JourneyLineLegend("예정 경로", JourneyRouteColor)
                    if (liveTrail != null) JourneyLineLegend("이동 기록", JourneyHistoryColor)
                }
                Text(liveConnection, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                Text("이동 기록은 귀가 확인 중 수신한 위치부터 표시됩니다.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                if (loading) Text("경로 정보를 확인하고 있어요.", color = TextMuted)
                else if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { revision++ }) { Text("다시 시도") }
                } else if (route == null) Text("공유된 경로가 없어요.", color = TextMuted)
            }
        }
    }
}

@Composable
private fun JourneyLineLegend(label: String, hex: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(width = 16.dp, height = 4.dp).background(Color(android.graphics.Color.parseColor(hex)), CircleShape))
        Text(label, color = TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

private fun vibrateAlert(context: Context, durationMs: Long) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    } ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createOneShot(durationMs, if (durationMs == 900L) 255 else 100))
    } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(durationMs)
    }
}

private fun guardianJourneyAlert(context: Context, session: String, message: String) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val channel = "guardian_journey_changes"
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(NotificationChannel(channel, "보호 대상자 귀가 알림", NotificationManager.IMPORTANCE_HIGH))
    }
    if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS,
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val intent = Intent(context, InternalNotificationActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra("type", "RISK_EVENT_UPDATED")
        .putExtra("sessionId", session)
    val pendingIntent = PendingIntent.getActivity(
        context,
        session.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    manager.notify(
        session,
        message.hashCode(),
        androidx.core.app.NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("SafePath 귀가 알림")
            .setContentText(message)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .build(),
    )
}

private fun guardianStartTime(value: String): String {
    return try {
        val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(value.take(19)) ?: return value
        java.text.SimpleDateFormat("M월 d일 a h:mm", java.util.Locale.KOREA).format(date)
    } catch (_: Exception) {
        value
    }
}

@Composable
private fun GuardianStatePanel(title: String, description: String) {
    Surface(color = Color.White, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Shield, null, tint = SafeBlue, modifier = Modifier.size(40.dp))
            Text(title, fontWeight = FontWeight.Bold, color = TextMain)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center)
        }
    }
}

private fun guardianStatusPriority(status: String?): Int = when (status) {
    "EMERGENCY" -> 0
    "RISK_SUSPECTED" -> 1
    "SAFE" -> 2
    else -> 3
}

private fun guardianColor(status: String?) = when (status) {
    "SAFE" -> Color(0xFF20824D)
    "RISK_SUSPECTED" -> Color(0xFFBC6300)
    "EMERGENCY" -> DangerRed
    else -> TextMuted
}

private fun guardianStatusLabel(status: String?): String = when (status) {
    "EMERGENCY" -> "위험상황"
    "RISK_SUSPECTED" -> "위험 의심"
    "SAFE" -> "안전"
    else -> "상태 미확인"
}

private fun List<ActiveGuardianSession>.sortedGuardianSessions(): List<ActiveGuardianSession> =
    sortedWith(compareBy<ActiveGuardianSession> { guardianStatusPriority(it.status) }.thenByDescending { it.startedAt })
