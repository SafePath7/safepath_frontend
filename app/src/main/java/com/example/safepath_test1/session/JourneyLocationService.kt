package com.example.safepath_test1.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.safepath_test1.MainActivity
import com.example.safepath_test1.R
import com.example.safepath_test1.api.SharedHttpClient
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class DeviationQuestion(val uid: String, val session: String, val id: String)
internal val deviationQuestion = kotlinx.coroutines.flow.MutableStateFlow<DeviationQuestion?>(null)

class JourneyLocationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client: OkHttpClient = SharedHttpClient.base.newBuilder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private var socket: WebSocket? = null
    private var retry: Job? = null
    private var channelId: String? = null
    private var ownerUid: String? = null
    private var subscribed = false
    private var latest: Location? = null
    private lateinit var pendingLocations: LocationQueue
    private var inFlight: Long? = null
    private var retryDelayMillis = 1_000L
    private var sender: Job? = null
    private var phoneVoice: Job? = null
    private var voiceSourceMonitor: Job? = null
    private var riskRecording: Job? = null
    private var inFlightTimestamp: Long? = null
    private var sentAt = 0L
    private var currentStatusText: String = "위치 연결 중"
    private var locations: LocationManager? = null
    private val listener = LocationListener { location ->
        if (location.accuracy >= 0 && location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0) {
            latest = location
        }
    }
    private val authListener = FirebaseAuth.AuthStateListener {
        if (ownerUid != null && it.currentUser?.uid != ownerUid) stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        locations = getSystemService(LocationManager::class.java)
        pendingLocations = LocationQueue(this)
        FirebaseAuth.getInstance().addAuthStateListener(authListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uid = intent?.getStringExtra("uid") ?: return stopAndReturn()
        val channel = intent.getStringExtra("channel") ?: return stopAndReturn()
        if (FirebaseAuth.getInstance().currentUser?.uid != uid || !channel.matches(Regex("[A-Za-z0-9_-]{1,200}"))) {
            return stopAndReturn()
        }
        val hasLocationPermission =
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasLocationPermission) return stopAndReturn()

        val sessions = getSharedPreferences("backend_sessions", MODE_PRIVATE)
        val wantPhoneVoice = sessions.getBoolean("$uid.phone_voice", false) &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val serviceTypes = buildForegroundServiceTypes(includeMicrophone = wantPhoneVoice || phoneVoice?.isActive == true)
        if (!promoteForeground(currentStatusText, serviceTypes)) {
            // If microphone FGS promotion was rejected, fall back to location-only FGS.
            val locationOnly = buildForegroundServiceTypes(includeMicrophone = false)
            if (!promoteForeground(currentStatusText, locationOnly)) return stopAndReturn()
        }

        if (ownerUid == uid && channelId == channel) return START_NOT_STICKY
        riskRecording?.cancel()
        voiceSourceMonitor?.cancel()
        phoneVoice?.cancel()
        phoneVoice = null
        socket?.cancel()
        retry?.cancel()
        sender?.cancel()
        latest = null
        retryDelayMillis = 1_000L
        currentStatusText = "위치 연결 중"
        ownerUid = uid
        channelId = channel
        subscribed = false
        inFlight = null
        val manager = locations
        manager?.removeUpdates(listener)
        if (manager != null) {
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                try {
                    if (manager.allProviders.contains(provider)) {
                        manager.requestLocationUpdates(provider, 5_000L, 0f, listener)
                    }
                } catch (e: SecurityException) {
                    Log.w("JourneyLocation", "Location permission unavailable", e)
                } catch (e: IllegalArgumentException) {
                    Log.w("JourneyLocation", "Location provider unavailable: $provider", e)
                }
            }
        }
        sessions.getString(uid, null)?.let { session ->
            riskRecording = scope.launch { monitorRiskRecording(applicationContext, uid, session) }
        }
        voiceSourceMonitor = scope.launch { monitorPhoneVoiceSource(uid, channel) }
        connect()
        sender = scope.launch {
            var lastStoredAt = 0L
            while (channelId == channel && ownerUid == uid) {
                delay(500)
                if (inFlight != null && System.currentTimeMillis() - sentAt > 15_000) {
                    socket?.cancel()
                    inFlight = null
                }
                val location = latest
                if (location != null && isFreshLocation(location) &&
                    System.currentTimeMillis() - lastStoredAt >= 5_000) {
                    try {
                        withContext(Dispatchers.IO) { pendingLocations.add(uid, channel, location) }
                        lastStoredAt = System.currentTimeMillis()
                        latest = null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("JourneyLocation", "Could not save location for retry", e)
                        updateNotification("위치 저장 실패")
                    }
                }
                val queued = if (subscribed && inFlight == null) {
                    withContext(Dispatchers.IO) { pendingLocations.first(uid, channel) }
                } else null
                if (queued != null) {
                    val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.format(Date(queued.capturedAt))
                    val body = JSONObject().put("latitude", queued.latitude).put("longitude", queued.longitude)
                        .put("capturedAt", stamp)
                    queued.accuracy?.let { body.put("accuracyMeters", it) }
                    if (socket?.send("SEND\ndestination:/app/connections/$channel/locations\ncontent-type:application/json\nreceipt:location-${queued.id}\n\n$body\u0000") == true) {
                        inFlightTimestamp = queued.capturedAt
                        inFlight = queued.id
                        sentAt = System.currentTimeMillis()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildForegroundServiceTypes(includeMicrophone: Boolean): Int {
        var types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        if (includeMicrophone && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    private fun promoteForeground(status: String, types: Int): Boolean =
        try {
            ServiceCompat.startForeground(this, 4301, notification(status), types)
            true
        } catch (e: SecurityException) {
            Log.w("JourneyLocation", "startForeground rejected (SecurityException)", e)
            false
        } catch (e: IllegalStateException) {
            Log.w("JourneyLocation", "startForeground rejected (IllegalStateException)", e)
            false
        }

    private fun updateNotification(status: String) {
        currentStatusText = status
        getSystemService(NotificationManager::class.java)?.notify(4301, notification(status))
    }

    private fun isFreshLocation(location: Location): Boolean {
        val elapsedNanos = location.elapsedRealtimeNanos
        if (elapsedNanos > 0L) {
            val ageNanos = SystemClock.elapsedRealtimeNanos() - elapsedNanos
            return ageNanos in 0..15_000_000_000L
        }
        return abs(System.currentTimeMillis() - location.time) <= 15_000L
    }

    private fun connect() {
        val uid = ownerUid ?: return
        val channel = channelId ?: return
        retry?.cancel()
        retry = scope.launch {
            try {
                val user = FirebaseAuth.getInstance().currentUser
                check(user?.uid == uid)
                val token = user.getIdToken(retryDelayMillis > 1_000L).await().token ?: error("Missing token")
                val base = com.example.safepath_test1.api.checkedAccountBaseUrl(
                    getString(R.string.safepath_api_base_url), com.example.safepath_test1.BuildConfig.DEBUG
                ).trimEnd('/')
                val url = when {
                    base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
                    base.startsWith("http://") && com.example.safepath_test1.BuildConfig.DEBUG -> "ws://" + base.removePrefix("http://")
                    else -> error("Invalid server address")
                }
                if (ownerUid != uid || channelId != channel) return@launch
                socket = client.newWebSocket(Request.Builder().url("$url/ws").build(), object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("CONNECT\naccept-version:1.2\nheart-beat:0,0\nAuthorization:Bearer $token\n\n\u0000")
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val normalized = text.replace("\r\n", "\n")
                        for (rawFrame in normalized.split('\u0000')) {
                            val frame = rawFrame.trimStart('\n')
                            if (frame.isEmpty()) continue
                            handleStompFrame(webSocket, uid, channel, frame)
                        }
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = reconnect(webSocket)
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = reconnect(webSocket)
                })
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                scheduleRetry()
            }
        }
    }

    private fun handleStompFrame(webSocket: WebSocket, uid: String, channel: String, frame: String) {
        when {
            frame.startsWith("CONNECTED\n") -> {
                webSocket.send("SUBSCRIBE\nid:deviation\ndestination:/topic/connections/$channel/route-deviation\n\n\u0000")
                webSocket.send("SUBSCRIBE\nid:location\ndestination:/topic/connections/$channel/locations\nreceipt:joined\n\n\u0000")
                scope.launch {
                    if (socket === webSocket) {
                        retryDelayMillis = 1_000L
                        subscribed = true
                        updateNotification("위치 서버 연결됨")
                    }
                }
            }
            frame.startsWith("RECEIPT\n") -> {
                val receiptId = frame.lineSequence().takeWhile { it.isNotEmpty() }
                    .firstOrNull { it.startsWith("receipt-id:") }
                    ?.removePrefix("receipt-id:")
                    ?.trim()
                if (receiptId != null && receiptId.startsWith("location-")) {
                    val ackId = receiptId.removePrefix("location-").toLongOrNull()
                    if (ackId != null) {
                        scope.launch {
                            if (socket === webSocket && ownerUid == uid && inFlight == ackId) {
                                withContext(Dispatchers.IO) { pendingLocations.remove(uid, channel, ackId) }
                                inFlight = null
                            }
                        }
                    }
                }
            }
            frame.startsWith("MESSAGE\n") -> {
                val data = runCatching { JSONObject(frame.substringAfter("\n\n")) }.getOrNull() ?: return
                val headers = frame.lineSequence().takeWhile { it.isNotEmpty() }.toSet()
                scope.launch {
                    if (socket !== webSocket || ownerUid != uid) return@launch
                    if (headers.contains("subscription:deviation")) {
                        val session = data.optString("sessionId")
                        val question = data.optString("questionId")
                        if (session.isNotBlank() &&
                            runCatching { java.util.UUID.fromString(question) }.isSuccess
                        ) {
                            deviationQuestion.value = DeviationQuestion(uid, session, question)
                        }
                    } else {
                        val instant = parseCapturedAt(data.optString("capturedAt"))
                        val id = inFlight
                        if (id != null && instant != null && instant == inFlightTimestamp) {
                            withContext(Dispatchers.IO) { pendingLocations.remove(uid, channel, id) }
                            inFlight = null
                        }
                    }
                }
            }
            frame.startsWith("ERROR\n") -> webSocket.cancel()
        }
    }

    private fun reconnect(failed: WebSocket) {
        scope.launch {
            if (socket !== failed) return@launch
            socket = null
            subscribed = false
            inFlight = null
            updateNotification("위치 연결 재시도 중")
            scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        val waitMillis = retryDelayMillis
        retryDelayMillis = (waitMillis * 2).coerceAtMost(60_000L)
        retry = scope.launch { delay(waitMillis); connect() }
    }

    private suspend fun monitorPhoneVoiceSource(uid: String, channel: String) {
        val sessions = getSharedPreferences("backend_sessions", MODE_PRIVATE)
        if (!sessions.getBoolean("$uid.phone_voice", false)) return
        var voiceFailureBackoffMs = 5_000L
        var nextVoiceAttemptAt = 0L
        while (ownerUid == uid && channelId == channel) {
            if (canUsePhoneMicrophone(applicationContext)) {
                val now = SystemClock.elapsedRealtime()
                if (phoneVoice?.isActive != true && now >= nextVoiceAttemptAt) {
                    val started = startPhoneVoice(uid, channel) {
                        nextVoiceAttemptAt = SystemClock.elapsedRealtime() + voiceFailureBackoffMs
                        voiceFailureBackoffMs = (voiceFailureBackoffMs * 2).coerceAtMost(30_000L)
                    }
                    if (started) {
                        voiceFailureBackoffMs = 5_000L
                    } else {
                        nextVoiceAttemptAt = now + voiceFailureBackoffMs
                        voiceFailureBackoffMs = (voiceFailureBackoffMs * 2).coerceAtMost(30_000L)
                    }
                }
            } else if (phoneVoice != null) {
                phoneVoice?.cancelAndJoin()
                phoneVoice = null
                phoneVoiceState.value = null
                promoteForeground(currentStatusText, buildForegroundServiceTypes(includeMicrophone = false))
            }
            delay(1_000)
        }
    }

    private fun startPhoneVoice(uid: String, channel: String, onFailure: () -> Unit): Boolean {
        val sessions = getSharedPreferences("backend_sessions", MODE_PRIVATE)
        if (sessions.getString("$uid.channel", null) != channel || !sessions.getBoolean("$uid.phone_voice", false)) return false
        val session = sessions.getString(uid, null) ?: return false
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!promoteForeground(currentStatusText, buildForegroundServiceTypes(includeMicrophone = true))) {
                phoneVoiceState.value = PhoneVoiceState(uid, session, "UNAVAILABLE")
                return false
            }
        }
        phoneVoice = scope.launch {
            try {
                updateNotification(currentStatusText)
                detectPhoneVoice(applicationContext, uid, session)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                phoneVoiceState.value = PhoneVoiceState(uid, session, "UNAVAILABLE")
                Log.w("JourneyLocationService", "Phone voice detection stopped", error)
                onFailure()
            } finally {
                phoneVoice = null
            }
        }
        return true
    }

    private fun notification(status: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager?.createNotificationChannel(NotificationChannel("journey_location", "안전귀가 위치 공유", NotificationManager.IMPORTANCE_LOW))
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "journey_location")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("안전귀가 진행 중")
            .setContentText(if (phoneVoice?.isActive == true) "$status · 휴대폰 음성 감지" else status).setContentIntent(pending).setOngoing(true).build()
    }

    private fun stopAndReturn(): Int { stopSelf(); return START_NOT_STICKY }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        deviationQuestion.value = null
        phoneVoiceState.value = null
        channelId = null
        ownerUid = null
        subscribed = false
        FirebaseAuth.getInstance().removeAuthStateListener(authListener)
        locations?.removeUpdates(listener)
        socket?.close(1000, "session ended")
        scope.cancel()
        pendingLocations.close()
        super.onDestroy()
    }
}

internal fun parseCapturedAt(value: String): Long? = runCatching {
    val utc = when {
        value.endsWith("Z") -> value.removeSuffix("Z")
        value.endsWith("+00:00") -> value.removeSuffix("+00:00")
        else -> return null
    }
    val date = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
    }.parse(utc.take(19)) ?: return null
    val fraction = utc.substringAfter('.', "")
    require(fraction.length <= 9 && fraction.all(Char::isDigit))
    date.time + fraction.take(3).padEnd(3, '0').toLong()
}.getOrNull()
