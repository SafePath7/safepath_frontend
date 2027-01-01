package com.example.safepath_test1

import androidx.compose.foundation.layout.navigationBarsPadding

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.safepath_test1.session.JourneyEndAuth
import com.example.safepath_test1.session.deviationQuestion
import com.example.safepath_test1.session.dismissEarlierRiskEventsWithRetry
import com.example.safepath_test1.session.noteConfirmedRecordingEvent
import com.example.safepath_test1.session.releaseConfirmedRisk
import com.example.safepath_test1.session.updateRiskEventIfPending
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.model.PlaceSelection
import com.example.safepath_test1.ui.SafePathTab
import com.example.safepath_test1.ui.components.FloatingBottomBarHeight
import com.example.safepath_test1.ui.components.SafePathBottomBar
import com.example.safepath_test1.ui.guardian.FriendsScreen
import com.example.safepath_test1.ui.home.HomeScreen
import com.example.safepath_test1.ui.home.RouteDeviationScreen
import com.example.safepath_test1.ui.login.LoginPage
import com.example.safepath_test1.ui.login.SignupScreen
import com.example.safepath_test1.ui.profile.ProfileScreen
import com.example.safepath_test1.ui.theme.AppBackground
import com.example.safepath_test1.ui.theme.SafePathTheme
import com.example.safepath_test1.wear.WatchAlertState
import com.example.safepath_test1.wear.WearRouteDeviation
import com.example.safepath_test1.wear.WearSosConfirm
import com.example.safepath_test1.wear.comm.RouteDeviationStates
import com.example.safepath_test1.wear.comm.SosRequestActions
import com.example.safepath_test1.wear.WearMessenger
import com.example.safepath_test1.wear.ReleaseAuthMethod
import com.example.safepath_test1.wear.authenticateRelease
import com.example.safepath_test1.wear.cancelSosNotification
import com.example.safepath_test1.wear.releaseAuthMethod
import com.example.safepath_test1.wear.serverRiskStatus
import com.example.safepath_test1.api.RiskEventDetail
import com.google.firebase.auth.FirebaseAuth
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.accountErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SafePathMain(onLogout: () -> Unit, permissionRevision: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backendRepository = remember(context) { com.example.safepath_test1.api.BackendRepository(context) }
    var sentSos by rememberSaveable { mutableStateOf(false) }
    var sosPending by remember { mutableStateOf(false) }
    var sosResultMessage by rememberSaveable { mutableStateOf("") }
    val watchAlertAt by WatchAlertState.requestedAt.collectAsState()
    var hiddenAlertAt by remember { mutableStateOf<Long?>(null) }
    var releasePending by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedTab by rememberSaveable { mutableStateOf(SafePathTab.Home.name) }
    val notificationOpenProtection by com.example.safepath_test1.api.NotificationNavigation.openProtection.collectAsState()
    LaunchedEffect(notificationOpenProtection) {
        if (notificationOpenProtection != null) {
            selectedTab = SafePathTab.Guardian.name
        }
    }
    val notificationOpenFriends by com.example.safepath_test1.api.NotificationNavigation.openFriends.collectAsState()
    LaunchedEffect(notificationOpenFriends) {
        if (notificationOpenFriends) {
            selectedTab = SafePathTab.Friends.name
            com.example.safepath_test1.api.NotificationNavigation.consumeFriends()
        }
    }
    DisposableEffect(Unit) {
        WearSosConfirm.setUiAttached(true)
        onDispose { WearSosConfirm.setUiAttached(false) }
    }
    var currentLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var locationUpdatedAt by remember { mutableStateOf<Long?>(null) }
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    val sessions = remember(context) { context.getSharedPreferences("backend_sessions", android.content.Context.MODE_PRIVATE) }
    var selectedGuardianNames by remember(uid) { mutableStateOf<List<String>>(emptyList()) }
    var sessionId by remember(uid) { mutableStateOf(uid?.let { sessions.getString(it, null) }) }
    var sessionRoute by remember(uid) { mutableStateOf<com.example.safepath_test1.api.SelectedRouteBody?>(null) }
    LaunchedEffect(uid, sessionId) {
        val activeUid = uid
        val activeSession = sessionId
        val storedSession = activeUid?.let { sessions.getString("$it.guardians_session", null) }
        val storedNames = activeUid?.let { sessions.getString("$it.guardian_names", null) }
        selectedGuardianNames = if (activeSession != null && storedSession == activeSession && storedNames != null) {
            runCatching {
                val names = org.json.JSONArray(storedNames)
                (0 until names.length()).map { names.getString(it) }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }
    var riskRefresh by remember { mutableIntStateOf(0) }
    val question by deviationQuestion.collectAsState()
    question?.takeIf { it.uid == uid && it.session == sessionId }?.let { notice ->
        var sending by remember(notice) { mutableStateOf(false) }
        var answerError by remember(notice) { mutableStateOf<String?>(null) }
        var manualAttempted by remember(notice) { mutableStateOf(false) }
        var timeoutAccepted by rememberSaveable(notice.id) { mutableStateOf(false) }
        var timeoutEventId by rememberSaveable(notice.id) { mutableStateOf<Long?>(null) }
        val detectedAt = rememberSaveable(notice.id) {
            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }.format(java.util.Date())
        }
        LaunchedEffect(notice.id) {
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                notifyRouteDeviationInBackground(context)
            }
        }
        fun answer(value: String) {
            if (sending) return
            if (value == "YES" || value == "NO") manualAttempted = true
            sending = true
            answerError = null
            scope.launch {
                try {
                    if (deviationQuestion.value !== notice) return@launch
                    if (value != "TIMEOUT" || !timeoutAccepted) {
                        backendRepository.answerDeviation(notice.session, notice.id, value)
                        if (value == "TIMEOUT") timeoutAccepted = true
                    }
                    if (value == "TIMEOUT") {
                        val eventId = timeoutEventId ?: backendRepository.createRiskEvent(
                            com.example.safepath_test1.api.RiskEventRequest(
                                sessionId = notice.session,
                                eventType = "ROUTE_TIMEOUT",
                                description = "경로 이탈 확인에 15초 동안 응답하지 않았습니다.",
                                detectedAt = detectedAt,
                                eventKey = notice.id,
                            ),
                        ).id.also { timeoutEventId = it }
                        backendRepository.updateRiskEventStatus(eventId, "CONFIRMED")
                        riskRefresh++
                    }
                    deviationQuestion.compareAndSet(notice, null)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val status = (error as? retrofit2.HttpException)?.code()
                    if (status in listOf(403, 404, 409)) {
                        deviationQuestion.compareAndSet(notice, null)
                        android.widget.Toast.makeText(context, accountErrorMessage(error), android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        answerError = accountErrorMessage(error)
                    }
                    return@launch
                } finally {
                    sending = false
                }

                if (value == "YES") {
                    // Keep the existing route visible while fetching the recalculated route.
                    repeat(3) { attempt ->
                        if (sessionId != notice.session || FirebaseAuth.getInstance().currentUser?.uid != notice.uid) return@repeat
                        try {
                            val updatedRoute = backendRepository.sessionStatus(notice.session).selectedRoute
                            if (sessionId == notice.session && FirebaseAuth.getInstance().currentUser?.uid == notice.uid && updatedRoute != null) {
                                sessionRoute = updatedRoute
                                return@repeat
                            }
                        } catch (error: CancellationException) { throw error }
                        catch (error: Exception) {
                            Log.w("SafePathMain", "Could not refresh route after deviation response", error)
                            if ((error as? retrofit2.HttpException)?.code() in listOf(403, 404)) return@repeat
                        }
                        if (attempt < 2) delay(3_000)
                    }
                }
            }
        }
        val deadline = rememberSaveable(notice.id) {
            android.os.SystemClock.elapsedRealtime() + 15_000L
        }
        var remainingSeconds by remember(notice.id) { mutableIntStateOf(15) }
        // 경로 이탈 질문을 워치에도 띄우고(명세 W-03), 질문이 닫히면 워치도 닫는다.
        // 마감 시각을 같이 보내 폰과 워치가 같은 남은 초를 보여 준다.
        DisposableEffect(notice.id) {
            val left = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val deadlineAt = System.currentTimeMillis() + left
            fun sendToWatch(state: String) =
                WearMessenger.sendRouteDeviationCheck(context, notice.id, state, deadlineAt)
            sendToWatch(RouteDeviationStates.OPEN)
            onDispose { sendToWatch(RouteDeviationStates.CLOSED) }
        }
        // 워치에서 답하면 이 화면에서 누른 것과 똑같이 answer()로 처리한다.
        val watchDeviationAnswer by WearRouteDeviation.answer.collectAsState()
        LaunchedEffect(watchDeviationAnswer) {
            val reply = watchDeviationAnswer ?: return@LaunchedEffect
            val fresh = WearRouteDeviation.consume(reply)
            if (fresh && reply.questionId == notice.id) answer(reply.answer)
        }
        LaunchedEffect(notice.id, deadline) {
            while (true) {
                val remaining = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0)
                remainingSeconds = ((remaining + 999) / 1_000).toInt()
                if (remaining == 0L) break
                delay((remaining - 1) % 1_000 + 1)
            }
            androidx.compose.runtime.snapshotFlow { sending }.first { !it }
            if (deviationQuestion.value === notice && !manualAttempted) answer("TIMEOUT")
        }
        RouteDeviationScreen(
            remainingSeconds = remainingSeconds,
            onRetryTimeout = { answer("TIMEOUT") },
            onDismissAfterError = { deviationQuestion.compareAndSet(notice, null) },
            sending = sending,
            error = answerError,
            onReroute = { answer("YES") },
            onKeepRoute = { answer("NO") },
        )
    }
    fun startLocationSharing(userId: String, channel: String) {
        val intent = android.content.Intent(context, com.example.safepath_test1.session.JourneyLocationService::class.java)
            .putExtra("uid", userId).putExtra("channel", channel)
        ContextCompat.startForegroundService(context, intent)
    }
    var journeyPending by remember(uid) { mutableStateOf(sessionId != null) }
    var origin by
        rememberSaveable(stateSaver = placeSelectionSaver) { mutableStateOf(PlaceSelection()) }
    var destination by
        rememberSaveable(stateSaver = placeSelectionSaver) { mutableStateOf(PlaceSelection()) }
    val journeyActive = sessionId != null
    fun clearJourneyGuidance() {
        sessionId = null
        sessionRoute = null
        destination = PlaceSelection()
        origin = currentLocation?.let { PlaceSelection("현재 위치", it.latitude, it.longitude) } ?: PlaceSelection()
        JourneyEndAuth.clear()
        WearMessenger.sendIdle(context)
    }
    LaunchedEffect(sessionId, sessionRoute, currentLocation) {
        if (sessionId == null) return@LaunchedEffect
        val route = sessionRoute ?: return@LaunchedEffect
        val points = org.json.JSONArray()
        route.coordinates.forEach { points.put(org.json.JSONArray().put(it.longitude).put(it.latitude)) }
        val line = org.json.JSONObject().put("type", "LineString").put("coordinates", points).toString()
        val dest = route.coordinates.lastOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
        while (true) {
            WearMessenger.sendRouteFound(
                context, route.type, route.destinationName, route.distanceMeters, line,
                dest,
                currentLocation,
            )
            // Keep watch status fresh even when the user stays stationary for >10 minutes.
            delay(3 * 60_000L)
        }
    }
    val phoneVoice by com.example.safepath_test1.session.phoneVoiceState.collectAsState()
    val activeVoice = phoneVoice?.takeIf { it.uid == uid && it.sessionId == sessionId }
    val voiceEventId = activeVoice?.riskEventId
    var riskEvents by remember(uid, sessionId) { mutableStateOf(emptyList<RiskEventDetail>()) }
    var riskStatusLoaded by remember(uid, sessionId) { mutableStateOf(false) }
    var answeredStatuses by remember(uid, sessionId) { mutableStateOf(emptyMap<Long, String>()) }
    fun statusOf(event: RiskEventDetail) = answeredStatuses[event.id] ?: event.status
    val voiceEventStatus = voiceEventId?.let { id ->
        answeredStatuses[id] ?: riskEvents.firstOrNull { it.id == id }?.status
    }
    val confirmedRisk = riskEvents.any { statusOf(it) == "CONFIRMED" } ||
        answeredStatuses.containsValue("CONFIRMED")
    val checkVoiceRisk = voiceEventId != null && (voiceEventStatus == null || voiceEventStatus == "PENDING")
    val pendingRisk = checkVoiceRisk || riskEvents.any { statusOf(it) == "PENDING" }
    val sosBlocked = journeyActive && (watchAlertAt != null || confirmedRisk)
    LaunchedEffect(uid, sessionId, voiceEventId, riskRefresh) {
        val activeSession = sessionId ?: return@LaunchedEffect
        val activeUid = uid ?: return@LaunchedEffect
        var accountId: Long? = null
        while (true) {
            try {
                val userId = accountId ?: AccountRepository(context).profile().userId.also { accountId = it }
                val events = backendRepository.riskEvents(userId).filter {
                    it.userId == userId && it.sessionId == activeSession
                }
                if (FirebaseAuth.getInstance().currentUser?.uid == activeUid) {
                    riskEvents = events
                    riskStatusLoaded = true
                    answeredStatuses = answeredStatuses.filterKeys { id -> events.none { it.id == id && it.status != "PENDING" } }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("SafePathMain", "Could not refresh journey risk status", error)
            }
            delay(5_000)
        }
    }

    if (voiceEventId != null && checkVoiceRisk && !confirmedRisk) {
        var submitting by remember(voiceEventId) { mutableStateOf(false) }
        var answerError by remember(voiceEventId) { mutableStateOf<String?>(null) }
        fun answer(answer: String) {
            val status = serverRiskStatus(answer) ?: return
            if (submitting) return
            val activeUid = uid ?: return
            val activeSession = sessionId ?: return
            val answeredAt = System.currentTimeMillis()
            submitting = true
            answerError = null
            scope.launch {
                try {
                    val updatedStatus = updateRiskEventIfPending(
                        context,
                        backendRepository,
                        activeUid,
                        activeSession,
                        voiceEventId,
                        status,
                        reopenDismissed = answer == "HELP",
                    ).serverStatus
                    if (sessionId != activeSession || FirebaseAuth.getInstance().currentUser?.uid != activeUid) return@launch
                    answeredStatuses = answeredStatuses + (voiceEventId to updatedStatus)
                    if (updatedStatus == "CONFIRMED") riskRefresh++
                    // "괜찮아요"는 그때까지의 상황에 대한 답이다. 이 질문에 가려 답하지 못한 이전 이벤트도 닫는다.
                    if (status == "DISMISSED" && updatedStatus == "DISMISSED") {
                        scope.launch {
                            dismissEarlierRiskEventsWithRetry(
                                context, backendRepository, activeUid, activeSession, answeredAt,
                            )
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    answerError = "응답을 저장하지 못했습니다. 다시 시도해 주세요."
                    Log.w("SafePathMain", "Could not save phone risk answer", error)
                } finally {
                    submitting = false
                }
            }
        }
        AlertDialog(
            onDismissRequest = {},
            title = { Text("괜찮으신가요?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("휴대전화에서 위험이 의심되는 소리를 감지했어요. 지금 상태를 알려 주세요.")
                    answerError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { answer("HELP") },
                        enabled = !submitting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text(if (submitting) "응답 보내는 중…" else "도움이 필요해요") }
                    OutlinedButton(
                        onClick = { answer("SAFE") },
                        enabled = !submitting,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("괜찮아요") }
                }
            },
        )
    }

    val incomingInvite by com.example.safepath_test1.friends.GuardianInviteLink.code.collectAsState()
    LaunchedEffect(incomingInvite) {
        if (incomingInvite != null) selectedTab = SafePathTab.Friends.name
    }
    LaunchedEffect(uid) {
        if (uid == null) return@LaunchedEffect
        try {
            val profile = AccountRepository(context).profile()
            val rows = backendRepository.guardians()
            if (FirebaseAuth.getInstance().currentUser?.uid == uid) {
                com.example.safepath_test1.friends.cacheServerGuardians(context, uid, rows.filter {
                    it.userId == profile.userId && it.status == "ACCEPTED" && it.canViewLocation
                }.map { com.example.safepath_test1.ui.guardian.GuardianItem(it.id.toString(), it.guardianName, "보호자", "") })
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Log.w("SafePath", "Could not refresh guardians", e) }
        val saved = sessionId
        if (saved != null) {
            JourneyEndAuth.restore(context, uid, saved)
            try {
                sessionRoute = backendRepository.sessionStatus(saved).selectedRoute
                val channel = sessions.getString("$uid.channel", null)
                if (channel != null && isLocationPermissionGranted(context)) startLocationSharing(uid, channel)
            }
            catch (e: retrofit2.HttpException) {
                if (e.code() == 404) {
                    JourneyEndAuth.forget(context, uid, saved)
                    sessions.getString("$uid.channel", null)?.let { channel ->
                        withContext(Dispatchers.IO) {
                            com.example.safepath_test1.session.LocationQueue(context).use { it.clear(uid, channel) }
                        }
                    }
                    sessions.edit().remove(uid).remove("$uid.channel").remove("$uid.phone_voice").remove("$uid.guardians_session").remove("$uid.guardian_names").apply()
                    context.stopService(android.content.Intent(context, com.example.safepath_test1.session.JourneyLocationService::class.java))
                    clearJourneyGuidance()
                    android.widget.Toast.makeText(context, "서버에 활성 귀가 세션이 없어 복구할 수 없습니다.", android.widget.Toast.LENGTH_LONG).show()
                }
                else android.widget.Toast.makeText(context, accountErrorMessage(e), android.widget.Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { android.widget.Toast.makeText(context, accountErrorMessage(e), android.widget.Toast.LENGTH_LONG).show() }
        }
        journeyPending = false
    }
    LaunchedEffect(selectedTab) {
        if (selectedTab == SafePathTab.Home.name && !journeyPending) {
            val saved = uid?.let { sessions.getString(it, null) }
            if (saved != sessionId) {
                if (saved == null) clearJourneyGuidance() else sessionId = saved
            }
        }
    }
    var showSosConfirmation by rememberSaveable { mutableStateOf(false) }
    var showReleaseConfirmation by remember { mutableStateOf(false) }
    LaunchedEffect(sosBlocked) {
        if (sosBlocked) showSosConfirmation = false else showReleaseConfirmation = false
    }
    var hasLocationPermission by remember { mutableStateOf(isLocationPermissionGranted(context)) }
    LaunchedEffect(permissionRevision) {
        hasLocationPermission = isLocationPermissionGranted(context)
    }
    val trail = remember(uid, sessionId) { com.example.safepath_test1.ui.home.JourneyTrail() }
    var travelledLine by remember(uid, sessionId) { mutableStateOf<String?>(null) }
    AppLocationTracker(context, hasLocationPermission) { location, _, measuredAt ->
        if (!journeyActive || trail.append(location, measuredAt)) {
            currentLocation = location
            locationUpdatedAt = measuredAt
            if (journeyActive) travelledLine = trail.line()
        }
    }

    val confirmedEventIds = riskEvents.filter { statusOf(it) == "CONFIRMED" }.map { it.id }
    LaunchedEffect(uid, sessionId, confirmedEventIds, locationUpdatedAt) {
        val activeSession = sessionId ?: return@LaunchedEffect
        val route = trail.snapshot()
        if (route.isEmpty()) return@LaunchedEffect
        confirmedEventIds.forEach { eventId ->
            try {
                com.example.safepath_test1.ui.profile.saveRiskRouteImage(context, activeSession, eventId, route)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("SafePathMain", "Could not save confirmed risk route image", error)
            }
        }
    }

    val tab = SafePathTab.entries.find { it.name == selectedTab } ?: SafePathTab.Home
    BackHandler(enabled = tab != SafePathTab.Home) {
        selectedTab = if (tab == SafePathTab.Guardian) SafePathTab.Friends.name else SafePathTab.Home.name
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(if (tab == SafePathTab.Home) Color.White else AppBackground)
    ) {
        com.example.safepath_test1.ui.guardian.ActiveGuardianScreen(
            modifier = if (tab == SafePathTab.Guardian) Modifier.fillMaxSize().padding(bottom = 100.dp) else Modifier.size(0.dp),
            viewerLocation = currentLocation,
            visible = tab == SafePathTab.Guardian,
            onBack = { selectedTab = SafePathTab.Friends.name },
        )
        when (tab) {
            SafePathTab.Home ->
                HomeScreen(
                    currentLocation = currentLocation,
                    locationUpdatedAt = locationUpdatedAt,
                    hasLocationPermission = hasLocationPermission,
                    journeyActive = journeyActive,
                    journeyPending = journeyPending,
                    sessionRoute = sessionRoute,
                    travelledLine = travelledLine,
                    safetyStatus = when {
                        confirmedRisk -> "EMERGENCY"
                        pendingRisk -> "RISK_SUSPECTED"
                        riskStatusLoaded -> "SAFE"
                        else -> null
                    },
                    onJourneyStart = { route, _, destinationName, selectedRegistrations, _, _, _, _, routeType, phoneVoiceEnabled ->
                        if (journeyPending || sessionId != null) {
                            android.widget.Toast.makeText(context, "이미 진행 중인 귀가가 있습니다.", android.widget.Toast.LENGTH_LONG).show()
                        } else {
                        journeyPending = true
                        scope.launch {
                            try {
                                val user = uid ?: error("로그인이 필요합니다.")
                                val profile = AccountRepository(context).profile()
                                val registrations = backendRepository.guardians()
                                val selected = selectedRegistrations.map { id ->
                                    registrations.singleOrNull { it.id.toString() == id && it.userId == profile.userId && it.status == "ACCEPTED" && it.canViewLocation }
                                        ?: error("선택한 보호자의 연결 또는 위치 권한을 다시 확인해 주세요.")
                                }
                                check(selected.isNotEmpty()) { "위치 권한이 있는 보호자를 선택해 주세요." }
                                check(selected.map { it.guardianId }.distinct().size == selected.size) { "보호자가 중복 선택됐어요." }
                                val serverRoute = requireNotNull(route) { "경로를 선택해 주세요." }.let { value ->
                                    val points = value.geometryPoints.map { com.example.safepath_test1.api.RouteCoordinate(it.latitude, it.longitude) }
                                    check(points.size in 2..10000 && value.distanceMeters in 0.0..20000.0) { "서버에 전달할 경로 정보를 확인해 주세요." }
                                    val serverType = com.example.safepath_test1.api.serverRouteType(routeType)
                                    com.example.safepath_test1.api.SelectedRouteBody(serverType, points, value.distanceMeters,
                                        com.example.safepath_test1.location.NavigationRepository.travelSeconds(value),
                                        value.availableSafetyScore, destinationName.take(200))
                                }
                                val session = backendRepository.startSession(selected.map { it.guardianId }, serverRoute)
                                check(FirebaseAuth.getInstance().currentUser?.uid == user) { "로그인 계정이 변경되었습니다." }
                                val channel = session.channelId
                                val savedToDisk = withContext(Dispatchers.IO) {
                                    sessions.edit().putString(user, session.id).putString("$user.channel", channel).putBoolean("$user.phone_voice", phoneVoiceEnabled)
                                        .putString("$user.guardians_session", session.id)
                                        .putString("$user.guardian_names", org.json.JSONArray(selected.map { it.guardianName }).toString())
                                        .commit()
                                }
                                if (!savedToDisk) {
                                    runCatching { backendRepository.endSession(session.id) }
                                    error("세션을 기기에 저장하지 못했습니다.")
                                }
                                sessionId = session.id
                                sessionRoute = serverRoute
                                val savedAuth = withContext(Dispatchers.IO) {
                                    runCatching { JourneyEndAuth.save(context, user, session.id) }.getOrDefault(false)
                                }
                                if (!savedAuth) {
                                    android.widget.Toast.makeText(context, "종료 비밀번호 복구 정보를 저장하지 못했습니다. 앱을 닫으면 기기 잠금으로 종료할 수 있습니다.", android.widget.Toast.LENGTH_LONG).show()
                                }
                                val sharingStarted = channel != null && isLocationPermissionGranted(context) &&
                                    runCatching { startLocationSharing(user, channel) }.isSuccess
                                if (!sharingStarted) {
                                    android.widget.Toast.makeText(context, "귀가는 시작됐지만 위치 공유를 시작하지 못했습니다.", android.widget.Toast.LENGTH_LONG).show()
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                JourneyEndAuth.clear()
                                val message = if (e is retrofit2.HttpException && e.code() == 409) "이미 진행 중인 귀가가 있습니다." else accountErrorMessage(e)
                                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                            }
                            finally { journeyPending = false }
                        }
                        }
                    },
                    onJourneyEnd = {
                        journeyPending = true
                        scope.launch {
                            try {
                                val user = uid ?: error("로그인이 필요합니다.")
                                val id = sessionId ?: error("진행 중인 세션이 없습니다.")
                                try { backendRepository.endSession(id) } catch (e: retrofit2.HttpException) { if (e.code() != 404) throw e }
                                check(FirebaseAuth.getInstance().currentUser?.uid == user) { "로그인 계정이 변경되었습니다." }
                                val channel = sessions.getString("$user.channel", null)
                                sessions.edit().remove(user).remove("$user.channel").remove("$user.phone_voice").remove("$user.guardians_session").remove("$user.guardian_names").apply()
                                clearJourneyGuidance()
                                selectedTab = SafePathTab.Home.name
                                context.stopService(android.content.Intent(context, com.example.safepath_test1.session.JourneyLocationService::class.java))
                                JourneyEndAuth.forget(context, user, id)
                                if (channel != null) {
                                    withContext(Dispatchers.IO) {
                                        runCatching { com.example.safepath_test1.session.LocationQueue(context).use { it.clear(user, channel) } }
                                            .onFailure { Log.w("SafePathMain", "Could not clear ended journey location queue", it) }
                                    }
                                }
                                android.widget.Toast.makeText(context, "귀가 세션이 종료되었습니다.", android.widget.Toast.LENGTH_LONG).show()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { android.widget.Toast.makeText(context, accountErrorMessage(e), android.widget.Toast.LENGTH_LONG).show() }
                            finally { journeyPending = false }
                        }
                    },
                    origin = origin,
                    destination = destination,
                    onOriginChanged = { origin = it },
                    onDestinationChanged = { destination = it },
                    onSwap = {
                        val previousOrigin = origin
                        origin = destination
                        destination = previousOrigin
                    },
                    modifier = Modifier.fillMaxSize(),
                    riskReleaseEnabled = !releasePending,
                    onReleaseRisk = if (sosBlocked) ({ showReleaseConfirmation = true }) else null,
                )
            SafePathTab.Friends -> FriendsScreen(
                modifier = Modifier.navigationBarsPadding().padding(bottom = 88.dp),
                onMonitor = { selectedTab = SafePathTab.Guardian.name },
            )
            SafePathTab.Guardian -> Unit
            SafePathTab.Profile ->
                ProfileScreen(
                    hasLocationPermission = hasLocationPermission,
                    onLogout = onLogout,
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 80.dp),
                )
        }

        var sosEventId by rememberSaveable(uid, sessionId) { mutableStateOf<Long?>(null) }
        var sosEventKey by rememberSaveable(uid, sessionId) { mutableStateOf<String?>(null) }
        var sosEventTime by rememberSaveable(uid, sessionId) { mutableStateOf<String?>(null) }
        fun sendSos() {
            if (sosPending || sosBlocked) return
            showSosConfirmation = false
            sosPending = true
            val activeSession = sessionId
            val activeUid = uid
            scope.launch {
                try {
                    if (activeSession != null && activeUid != null) {
                        val key = sosEventKey ?: java.util.UUID.randomUUID().toString().also { sosEventKey = it }
                        val timestamp = sosEventTime ?: java.text.SimpleDateFormat(
                            "yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US,
                        ).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }.format(java.util.Date()).also { sosEventTime = it }
                        val eventId = sosEventId ?: backendRepository.createRiskEvent(
                            com.example.safepath_test1.api.RiskEventRequest(
                                sessionId = activeSession,
                                eventType = "SOS",
                                description = "귀가 중 사용자가 SOS를 요청했습니다.",
                                detectedAt = timestamp,
                                eventKey = key,
                            ),
                        ).id.also { sosEventId = it }
                        val result = backendRepository.updateRiskEventStatus(eventId, "CONFIRMED")
                        if (sessionId != activeSession || FirebaseAuth.getInstance().currentUser?.uid != activeUid) return@launch
                        check(result.status == "CONFIRMED") { "SOS 위험 상태를 확정하지 못했습니다." }
                        answeredStatuses = answeredStatuses + (eventId to result.status)
                        noteConfirmedRecordingEvent(context, activeUid, activeSession, eventId)
                        riskRefresh++
                        sosEventId = null
                        sosEventKey = null
                        sosEventTime = null
                        sosResultMessage = "SOS 위험 상황을 등록했습니다."
                        sentSos = true
                        return@launch
                    }
                    val result = backendRepository.sos()
                    sentSos = result.successCount > 0
                    sosResultMessage = if (selectedGuardianNames.isNotEmpty()) {
                        "${selectedGuardianNames.joinToString(", ")}에게 SOS 발송을 요청했습니다."
                    } else {
                        "SOS 발송을 요청했습니다."
                    }
                    val message = when {
                        result.successCount == 0 && result.failureCount == 0 -> "알림을 받을 수 있는 보호자가 없습니다."
                        result.successCount == 0 -> "SOS 알림 발송에 실패했습니다. 다른 방법으로 도움을 요청해 주세요."
                        else -> sosResultMessage
                    }
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                    showSosConfirmation = false
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { android.widget.Toast.makeText(context, accountErrorMessage(e), android.widget.Toast.LENGTH_LONG).show() }
                finally { sosPending = false }
            }
        }

        // 워치의 SOS 확인 요청을 폰 SOS와 같은 확인 창·sendSos()로 잇는다. 서버 발송은 폰의 sendSos()만 한다.
        val watchSosRequest by WearSosConfirm.request.collectAsState()
        LaunchedEffect(watchSosRequest) {
            val request = watchSosRequest ?: return@LaunchedEffect
            if (!WearSosConfirm.consume(request)) return@LaunchedEffect
            when (request.action) {
                SosRequestActions.OPEN, SosRequestActions.SEND -> {
                    WearSosConfirm.adopt(request.requestId)
                    when {
                        sosBlocked -> WearSosConfirm.reportAlreadySent(context, request.requestId)
                        request.action == SosRequestActions.OPEN -> showSosConfirmation = true
                        WearSosConfirm.claimSendRequest(request.requestId) -> sendSos()
                    }
                }
                SosRequestActions.CANCEL -> {
                    val current = WearSosConfirm.isCurrent(request.requestId)
                    if (!sosPending && current) showSosConfirmation = false
                }
            }
        }
        // 폰의 확인 창·발송 상태를 워치에 맞춘다(워치도 같은 확인 화면과 결과를 보여 준다).
        val sosConfirmShown = showSosConfirmation && !sosBlocked
        LaunchedEffect(sosConfirmShown, sosPending, sentSos, sosBlocked) {
            WearSosConfirm.syncPhone(context, sosConfirmShown, sosPending, sentSos, sosBlocked)
        }

        val sosButton: @Composable () -> Unit = {
            val openSos = {
                if (context.getSharedPreferences("safe_path_settings", android.content.Context.MODE_PRIVATE).getBoolean("sos_enabled", true)) {
                    if (journeyActive) showSosConfirmation = true else sendSos()
                }
                else android.widget.Toast.makeText(context, "설정에서 SOS 버튼을 활성화해 주세요.", android.widget.Toast.LENGTH_SHORT).show()
            }
            Surface(
                color = if (sosBlocked) com.example.safepath_test1.ui.theme.TextMuted
                    else com.example.safepath_test1.ui.theme.DangerRed,
                contentColor = Color.White,
                shape = CircleShape,
                shadowElevation = 6.dp,
            ) {
                Box(
                    modifier = Modifier.size(FloatingBottomBarHeight).combinedClickable(
                        role = Role.Button,
                        enabled = !sosBlocked && !sosPending,
                        onLongClickLabel = if (journeyActive) "SOS 전송 확인" else null,
                        onLongClick = if (journeyActive) openSos else null,
                        onClick = {
                            if (journeyActive) {
                                android.widget.Toast.makeText(context, "길게 누르면 SOS 전송을 확인합니다.", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                openSos()
                            }
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("SOS", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            }
        }
        SafePathBottomBar(
            selectedTab = tab,
            onTabSelected = { selectedTab = it.name },
            modifier = Modifier.align(Alignment.BottomCenter),
            trailingButton = if (journeyActive) sosButton else null,
        )

        if (sentSos) {
            AlertDialog(onDismissRequest = {}, title = { Text("SOS 요청 완료") },
                text = {
                    // SOS를 보낸 직후에 무심코 눌러 위험이 해제되지 않도록, 귀가 중에는 창만 닫고 해제는 따로 받는다.
                    Text(if (journeyActive) "$sosResultMessage\n상황이 끝나면 홈 화면에서 '위험 해제'를 눌러 주세요." else sosResultMessage)
                },
                confirmButton = { TextButton(onClick = { sentSos = false }) { Text("확인") } })
        }
        if (showSosConfirmation && !sosBlocked) {
            AlertDialog(
                onDismissRequest = { if (!sosPending) showSosConfirmation = false },
                title = { Text("보호자에게 SOS를 보낼까요?") },
                text = {
                    Text("수락된 보호자에게 SOS 알림을 보냅니다. 이번 귀가에서 선택하지 않은 보호자에게도 전달될 수 있습니다.")
                },
                confirmButton = {
                    Button(
                        enabled = !sosPending,
                        onClick = {
                            sendSos()
                        },
                    ) {
                        Text("SOS 전송")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { if (!sosPending) showSosConfirmation = false }) { Text("취소") }
                },
            )
        }

        // 워치 위험 확인 질문에서 도움을 요청했을 때(보호자 알림은 위험 확정으로 백엔드가 보낸다).
        // 폰 SOS 완료 창과 같은 모양으로 보여 주고, 본인 확인을 거쳐 해제하면 워치가 길안내 화면으로 돌아간다.
        var showReleasePinDialog by remember { mutableStateOf(false) }
        var releasePin by remember { mutableStateOf("") }
        var releasePinError by remember { mutableStateOf(false) }
        fun releaseWatch() {
            WearMessenger.sendRelease(context) { sent ->
                releasePending = false
                if (sent) {
                    WatchAlertState.clear()
                    cancelSosNotification(context)
                } else {
                    // Do not permanently wedge SOS if watch is disconnected; clear phone state after notifying.
                    WatchAlertState.clear()
                    cancelSosNotification(context)
                    android.widget.Toast.makeText(context, "워치 연결을 확인하지 못해 휴대폰 알림만 먼저 해제했습니다.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        // 본인 확인을 마친 뒤 부른다. 서버의 위험을 먼저 해제하고, 성공했을 때만 폰과 워치 화면을 해제한다.
        fun completeRelease() {
            releasePending = true
            val activeUid = uid
            val activeSession = sessionId
            if (activeUid == null || activeSession == null) {
                releaseWatch()
                return
            }
            val releasedAt = System.currentTimeMillis()
            scope.launch {
                try {
                    val changed = releaseConfirmedRisk(
                        context, backendRepository, activeUid, activeSession, releasedAt,
                    )
                    if (sessionId == activeSession && FirebaseAuth.getInstance().currentUser?.uid == activeUid) {
                        answeredStatuses = answeredStatuses + changed
                        riskRefresh++
                    }
                    releaseWatch()
                } catch (error: CancellationException) {
                    releasePending = false
                    throw error
                } catch (error: Exception) {
                    releasePending = false
                    Log.w("SafePathMain", "Could not release confirmed risk", error)
                    android.widget.Toast.makeText(context, "위험을 해제하지 못했습니다. 연결을 확인하고 다시 시도해 주세요.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        fun requestRelease() {
            if (releasePending) return
            val activity = context.findMainActivity()
            if (activity == null) {
                android.widget.Toast.makeText(context, "해제할 수 없습니다. 앱을 다시 열어 주세요.", android.widget.Toast.LENGTH_SHORT).show()
            } else if (releaseAuthMethod(activity) == ReleaseAuthMethod.PIN) {
                releasePin = ""
                releasePinError = false
                showReleasePinDialog = true
            } else {
                releasePending = true
                authenticateRelease(activity) { confirmed ->
                    if (confirmed) {
                        completeRelease()
                    } else {
                        releasePending = false
                        android.widget.Toast.makeText(context, "본인 확인에 실패해 해제하지 않았습니다.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        // 70초 무응답으로 확정되면 해제 창이 따로 뜨지 않으므로, 홈 화면의 "위험 해제" 버튼으로 해제한다.
        if (showReleaseConfirmation) {
            AlertDialog(
                onDismissRequest = { showReleaseConfirmation = false },
                title = { Text("위험 상황이 끝났나요?") },
                text = { Text("본인 확인 후 위험 상태를 해제합니다. 이후 새로운 위험이 감지되면 다시 확인합니다.") },
                confirmButton = {
                    TextButton(
                        enabled = !releasePending,
                        onClick = {
                            showReleaseConfirmation = false
                            requestRelease()
                        },
                    ) { Text("위험 해제") }
                },
                dismissButton = {
                    TextButton(onClick = { showReleaseConfirmation = false }) { Text("취소") }
                },
            )
        }
        val alertAt = watchAlertAt
        if (alertAt != null && hiddenAlertAt != alertAt) {
            AlertDialog(
                onDismissRequest = { if (!releasePending) hiddenAlertAt = alertAt },
                title = { Text("SOS 요청 완료") },
                text = { Text("워치에서 도움을 요청해 보호자에게 알렸습니다. 상황이 끝났으면 본인 확인 후 해제해 주세요.") },
                confirmButton = {
                    Button(
                        enabled = !releasePending,
                        onClick = { requestRelease() },
                    ) {
                        Text("확인 및 화면 해제")
                    }
                },
            )
        }
        if (showReleasePinDialog) {
            AlertDialog(
                onDismissRequest = { showReleasePinDialog = false },
                title = { Text("본인 확인") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedTextField(
                            value = releasePin,
                            onValueChange = { releasePin = it.filter(Char::isDigit).take(4); releasePinError = false },
                            label = { Text("종료 비밀번호 4자리") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                            isError = releasePinError,
                        )
                        if (releasePinError) Text("비밀번호가 일치하지 않습니다.", color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !releasePending && releasePin.length == 4, onClick = {
                        if (JourneyEndAuth.verifyEndPin(releasePin)) {
                            showReleasePinDialog = false
                            releasePin = ""
                            completeRelease()
                        } else {
                            releasePinError = true
                        }
                    }) { Text("확인") }
                },
                dismissButton = {
                    TextButton(onClick = { showReleasePinDialog = false }) { Text("취소") }
                },
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocationPermission = isLocationPermissionGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

private val placeSelectionSaver =
    mapSaver(
        save = { place ->
            mapOf(
                "name" to place.name,
                "latitude" to place.latitude,
                "longitude" to place.longitude,
            )
        },
        restore = { values ->
            PlaceSelection(
                values["name"] as String,
                values["latitude"] as Double?,
                values["longitude"] as Double?,
            )
        },
    )

private fun isLocationPermissionGranted(context: android.content.Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
}

private tailrec fun android.content.Context.findMainActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findMainActivity()
    else -> null
}

private fun notifyRouteDeviationInBackground(context: android.content.Context) {
    if (android.os.Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = context.getSystemService(android.app.NotificationManager::class.java) ?: return
    val intent = android.content.Intent(context, InternalNotificationActivity::class.java)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val pending = android.app.PendingIntent.getActivity(
        context,
        4305,
        intent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
    )
    manager.notify(
        4305,
        androidx.core.app.NotificationCompat.Builder(context, "safepath_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("경로에서 벗어났어요")
            .setContentText("15초 안에 응답하지 않으면 보호자에게 알림이 전송됩니다.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .build(),
    )
}
