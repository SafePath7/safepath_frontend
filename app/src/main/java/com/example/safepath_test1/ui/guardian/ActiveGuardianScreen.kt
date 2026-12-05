package com.example.safepath_test1.ui.guardian

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.example.safepath_test1.ui.theme.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.accountErrorMessage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.ui.map.SafePathKakaoMapView
import com.example.safepath_test1.ui.map.JourneyRouteColor
import com.example.safepath_test1.ui.map.JourneyHistoryColor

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
fun ActiveGuardianScreen(viewerLocation: GeoPoint? = null, modifier: Modifier = Modifier, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var revision by remember { mutableIntStateOf(0) }
    var rows by remember(uid) { mutableStateOf<List<ActiveGuardianSession>>(emptyList()) }
    var error by remember(uid) { mutableStateOf<String?>(null) }
    var loading by remember(uid) { mutableStateOf(true) }
    var selectedId by remember(uid) { mutableStateOf<String?>(null) }
    val target by com.example.safepath_test1.api.NotificationNavigation.openProtection.collectAsState()
    var notice by remember(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(uid, revision, target) {
        error = null; loading = true
        if (uid == null) { loading = false; return@LaunchedEffect }
        try {
            val api = BackendRepository(context)
            val me = AccountRepository(context).profile()
            val registrations = api.guardians().filter {
                it.guardianId == me.userId && it.status == "ACCEPTED" && it.canViewLocation
            }
            val active = registrations.mapNotNull { registration ->
                val session = api.activeSession(registration.userId)
                session?.let { ActiveGuardianSession(it.id, registration.userId, registration.userName, it.startedAt, registration.canViewStatus) }
            }
            check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
            val selectedSessions = SelectedGuardianSessions(context, uid)
            active.forEach { selectedSessions.record(it.userId, it.id) }
            target?.let { alert ->
                val sender = registrations.firstOrNull { it.userId == alert.userId }
                selectedId = when {
                    alert.type == "SESSION_ENDED" -> null
                    alert.sessionId != null -> active.firstOrNull { it.id == alert.sessionId }?.id
                    sender != null -> api.activeSession(sender.userId)?.id?.takeIf { id -> active.any { it.id == id } }
                    else -> null
                }
                notice = if (selectedId == null && alert.type !in setOf("SOS", "SESSION_ENDED"))
                    "이 알림에 해당하는 진행 중인 귀가를 확인할 수 없습니다." else null
                com.example.safepath_test1.api.NotificationNavigation.consume(alert)
            }
            val previousRows = rows.associateBy { it.id }
            rows = active.distinctBy { it.id }.map { row ->
                val previous = previousRows[row.id]?.takeIf { row.canViewStatus && it.canViewStatus }
                row.copy(locationStatus = previous?.locationStatus, riskStatus = previous?.riskStatus)
            }.sortedGuardianSessions()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { rows = emptyList(); selectedId = null; error = accountErrorMessage(e) }
        finally { loading = false }
    }
    // 서버의 목록 응답에는 상태가 없으므로 각 채널의 최신 상태를 구독한다.
    var live by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(true) }
    LaunchedEffect(uid) {
        if (uid != null) while (true) {
            delay(15_000)
            revision++
        }
    }
    fun updateRow(id: String, transform: (ActiveGuardianSession) -> ActiveGuardianSession) {
        val previous = rows.firstOrNull { it.id == id && it.canViewStatus } ?: return
        val updated = transform(previous)
        rows = rows.map { if (it.id == id) updated else it }.sortedGuardianSessions()
        if (previous.status != updated.status) {
            val duration = when (updated.status) { "EMERGENCY" -> 900L; "RISK_SUSPECTED" -> 250L; else -> 0L }
            if (duration > 0) {
                guardianJourneyAlert(context, id, "${previous.name}님의 귀가 상태가 ${if (updated.status == "EMERGENCY") "위험" else "위험 의심"}으로 변경됐어요.")
                val vibrator = context.getSystemService(android.os.Vibrator::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 26) vibrator?.vibrate(android.os.VibrationEffect.createOneShot(duration, if (duration == 900L) 255 else 100))
                else vibrator?.vibrate(duration)
            }
        }
    }

    val statusSessions = rows.filter { it.canViewStatus }.associate { it.id to it.userId }
    LaunchedEffect(uid, statusSessions) {
        if (uid == null) return@LaunchedEffect
        val api = BackendRepository(context)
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

    val sessionIds = rows.filter { live }.map { it.id }.sorted()
    LaunchedEffect(uid, sessionIds) {
        if (uid == null) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            sessionIds.forEach { id ->
                launch {
                    val backend = BackendRepository(context)
                    val archive = GuardianRouteArchive(context, uid, id)
                    val travelled = ArrayDeque(archive.read(planned = false))
                    var lastCapturedAt = Long.MIN_VALUE
                    val routeRefresh = launch {
                        while (true) {
                            try {
                                val route = backend.monitoringRoute(id)
                                if (route != null && FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                    archive.save(route.coordinates.map { GeoPoint(it.latitude, it.longitude) }, planned = true)
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                android.util.Log.w("ActiveGuardianScreen", "Could not archive planned route", error)
                            }
                            delay(10_000)
                        }
                    }
                    while (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                        try {
                            val channel = backend.monitoringChannel(id).channelId
                            guardianLocations(context, uid, channel).collect { update ->
                                if (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                                    updateRow(id) { it.copy(locationStatus = update.status) }
                                    if (update.capturedAt > lastCapturedAt) {
                                        lastCapturedAt = update.capturedAt
                                        val point = GeoPoint(update.latitude, update.longitude)
                                        if (travelled.lastOrNull() != point) {
                                            travelled.addLast(point)
                                            if (travelled.size > 10_000) travelled.removeFirst()
                                            try {
                                                archive.save(travelled.toList(), planned = false)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                android.util.Log.w("ActiveGuardianScreen", "Could not archive travelled route", error)
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: retrofit2.HttpException) {
                            if (e.code() in listOf(403, 404, 410)) {
                                rows = rows.filterNot { it.id == id }
                                if (selectedId == id) selectedId = null
                                routeRefresh.cancel()
                                return@launch
                            }
                        } catch (_: Exception) {
                            rows = rows.map { if (it.id == id) it.copy(locationStatus = null) else it }.sortedGuardianSessions()
                        }
                        rows = rows.map { if (it.id == id) it.copy(locationStatus = null) else it }.sortedGuardianSessions()
                        delay(5_000)
                    }
                    routeRefresh.cancel()
                }
            }
        }
    }
    val selected = rows.firstOrNull { it.id == selectedId }
    if (selected != null) {
        BackHandler { selectedId = null }
        Box(modifier.fillMaxSize()) {
            ActiveGuardianDetail(selected, viewerLocation, live, { live = it }, onBack = { selectedId = null }, modifier = Modifier.fillMaxSize())
            GuardianBackButton(onBack = { selectedId = null }, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp))
        }
        return
    }
    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("보호", style = MaterialTheme.typography.headlineLarge, color = TextMain)
                Text("소중한 사람의 귀가를 함께 확인해요", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            }
            IconButton(onClick = { revision++ }, enabled = !loading) { Icon(Icons.Default.Refresh, "새로고침", tint = SafeBlue) }
        }
        Surface(color = SafeBlue, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, null, tint = Color.White, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("보호 중인 귀가", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodyMedium)
                    Text(if (loading || error != null) "확인 중" else "${rows.size}명", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
        notice?.let { Text(it, color = DangerRed) }
        Text("진행 중인 귀가", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextMain)
        when {
            loading -> GuardianStatePanel("귀가 정보를 확인하고 있어요", "잠시만 기다려 주세요.")
            error != null -> {
                GuardianStatePanel("정보를 불러오지 못했어요", error!!)
                TextButton(onClick = { revision++ }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("다시 시도") }
            }
            uid == null -> GuardianStatePanel("로그인이 필요해요", "로그인 후 보호 중인 귀가를 확인할 수 있어요.")
            rows.isEmpty() -> GuardianStatePanel("현재 보호 중인 귀가가 없어요", "보호자로 선택된 귀가가 시작되면 이곳에서 확인할 수 있어요.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.id }) { row ->
                    Surface(onClick = { selectedId = row.id }, color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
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
private fun ActiveGuardianDetail(session: ActiveGuardianSession, viewerLocation: GeoPoint?, live: Boolean, setLive: (Boolean) -> Unit, onBack: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var route by remember(session.id, uid) { mutableStateOf<com.example.safepath_test1.api.SelectedRouteBody?>(null) }
    var error by remember(session.id, uid) { mutableStateOf<String?>(null) }
    var loading by remember(session.id, uid) { mutableStateOf(true) }
    var revision by remember(session.id, uid) { mutableIntStateOf(0) }
    var location by remember(session.id, uid) { mutableStateOf<GuardianLocation?>(null) }
    var connection by remember(session.id, uid) { mutableStateOf("연결 중") }
    var travelled by remember(session.id, uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(session.id, uid, revision) {
        error = null
        loading = true
        while (true) {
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
            delay(10_000)
        }
    }
    LaunchedEffect(session.id, uid, live) {
        if (!live) {
            location = null
            travelled = null
            connection = "실시간 위치 꺼짐"
            return@LaunchedEffect
        }
        if (uid == null) return@LaunchedEffect
        val trail = com.example.safepath_test1.ui.home.JourneyTrail()
        while (FirebaseAuth.getInstance().currentUser?.uid == uid) {
            try {
                connection = "연결 중"
                val channel = BackendRepository(context).monitoringChannel(session.id).channelId
                guardianLocations(context, uid, channel).collect { update ->
                    if (FirebaseAuth.getInstance().currentUser?.uid != uid) return@collect
                    if (trail.append(GeoPoint(update.latitude, update.longitude), update.capturedAt)) {
                        location = update
                        travelled = trail.line()
                    }
                    connection = "위치 수신 중"
                }
                connection = "연결이 끊겼어요. 다시 연결 중"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                connection = "연결할 수 없어요. 다시 연결 중"
            }
            delay(5_000)
        }
    }
    val current = location?.let { GeoPoint(it.latitude, it.longitude) }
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
            recenterToken = 0,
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
            travelledRouteGeoJson = travelled,
            showSafetyFacilities = false,
            modifier = Modifier.fillMaxSize(),
        )
        Surface(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp), color = Color.White, shape = RoundedCornerShape(18.dp), shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                Column(Modifier.weight(1f)) {
                    Text(session.name, fontWeight = FontWeight.Bold, color = TextMain)
                    Text(location?.let { "위치 갱신 " + java.text.SimpleDateFormat("M월 d일 a h:mm:ss", java.util.Locale.KOREA).format(java.util.Date(it.capturedAt)) } ?: "위치 수신 대기 중", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                Text(status, color = guardianColor(safety), style = MaterialTheme.typography.labelMedium)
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
                    if (travelled != null) JourneyLineLegend("이동 기록", JourneyHistoryColor)
                }
                Text(connection, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                Text("이동 기록은 이 화면을 연 뒤 수신한 위치부터 표시됩니다.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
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

private fun guardianJourneyAlert(context: android.content.Context, session: String, message: String) {
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    val channel = "guardian_journey_changes"
    if (android.os.Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(android.app.NotificationChannel(channel, "보호 대상자 귀가 알림", android.app.NotificationManager.IMPORTANCE_HIGH))
    }
    if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS,
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        return
    }
    manager.notify(session, message.hashCode(), androidx.core.app.NotificationCompat.Builder(context, channel)
        .setSmallIcon(android.R.drawable.ic_dialog_alert)
        .setContentTitle("SafePath 귀가 알림").setContentText(message).setAutoCancel(true).build())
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
