package com.example.safepath_test1.ui.profile

import android.media.MediaPlayer
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.RiskEventDetail
import com.example.safepath_test1.api.RiskMedia
import com.example.safepath_test1.api.accountErrorMessage
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.ui.guardian.GuardianRouteArchive
import com.example.safepath_test1.ui.guardian.SelectedGuardianSessions
import com.example.safepath_test1.ui.guardian.archivedRouteLine
import com.example.safepath_test1.ui.map.SafePathKakaoMapView
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val RiskHistoryPageSize = 6
private const val MaxAudioDownloadBytes = 20L * 1024L * 1024L

private data class RiskHistoryPerson(val userId: Long, val name: String, val registrationId: Long)

@Composable
internal fun GuardianRiskHistory(onClose: () -> Unit) {
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    val backend = remember(context) { BackendRepository(context) }
    var people by remember(uid) { mutableStateOf<List<RiskHistoryPerson>?>(null) }
    var person by remember(uid) { mutableStateOf<RiskHistoryPerson?>(null) }
    var event by remember(uid) { mutableStateOf<RiskEventDetail?>(null) }
    var page by remember(uid, person?.userId) { mutableIntStateOf(0) }
    var events by remember(person) { mutableStateOf<List<RiskEventDetail>?>(null) }
    var error by remember(uid, person) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(uid, person, refresh) {
        if (uid == null) return@LaunchedEffect
        val target = person
        val selectedSessions = SelectedGuardianSessions(context, uid)
        try {
            if (target == null) {
                val owner = AccountRepository(context).profile()
                people = backend.guardians().filter {
                    it.guardianId == owner.userId && it.status == "ACCEPTED" && it.canViewStatus && it.canViewLocation
                }.distinctBy { it.userId }.sortedBy { it.userName }.map { registration ->
                    runCatching { backend.activeSession(registration.userId) }.getOrNull()?.let { session ->
                        selectedSessions.record(registration.userId, session.id)
                    }
                    RiskHistoryPerson(registration.userId, registration.userName, registration.id)
                }
            } else {
                while (true) {
                    check(backend.checkPermission(target.registrationId, "STATUS").allowed &&
                        backend.checkPermission(target.registrationId, "LOCATION").allowed) {
                        "위험 기록을 볼 권한이 없습니다."
                    }
                    val allowedSessions = selectedSessions.sessionsFor(target.userId)
                    val confirmed = backend.riskEvents(target.userId).filter {
                        it.userId == target.userId &&
                            (it.status == "CONFIRMED" || it.status == "RESOLVED")
                    }
                    events = (if (allowedSessions.isNotEmpty()) {
                        confirmed.filter { it.sessionId in allowedSessions }.ifEmpty { confirmed }
                    } else {
                        confirmed
                    }).sortedByDescending { it.detectedAt }
                    page = page.coerceAtMost((events.orEmpty().size - 1).coerceAtLeast(0) / RiskHistoryPageSize)
                    error = null
                    delay(3_000)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = accountErrorMessage(failure)
        }
    }

    fun back() {
        when {
            event != null -> event = null
            person != null -> person = null
            else -> onClose()
        }
    }
    val title = person?.let { "${it.name}의 위험 기록" } ?: "위험 기록"
    val selected = event
    AlertDialog(
        onDismissRequest = { back() },
        title = { Text(title) },
        text = {
            when {
                error != null -> Text(error.orEmpty())
                selected != null -> RiskHistoryDetail(backend, selected, refresh, guardianView = true)
                person != null -> {
                    val records = events
                    when {
                        records == null -> CircularProgressIndicator()
                        records.isEmpty() -> Text("확정된 위험 기록이 없습니다.")
                        else -> {
                            val pageCount = (records.size + RiskHistoryPageSize - 1) / RiskHistoryPageSize
                            val pageRecords = records.drop(page * RiskHistoryPageSize).take(RiskHistoryPageSize)
                            Column {
                                key(page) {
                                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                                        items(pageRecords, key = { it.id }) { record ->
                                            TextButton(onClick = { event = record }) {
                                                Text(formatRiskTimeInKorea(record.detectedAt) + " · 위험 상황")
                                            }
                                        }
                                    }
                                }
                                if (pageCount > 1) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    ) {
                                        TextButton(enabled = page > 0, onClick = { page-- }) { Text("이전") }
                                        Text("${page + 1} / $pageCount")
                                        TextButton(enabled = page < pageCount - 1, onClick = { page++ }) { Text("다음") }
                                    }
                                }
                            }
                        }
                    }
                }
                people == null -> CircularProgressIndicator()
                people.isNullOrEmpty() -> Text("위험 기록을 볼 수 있는 보호 대상이 없습니다.")
                else -> LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(people.orEmpty(), key = { it.userId }) { member ->
                        TextButton(onClick = { person = member }) { Text("${member.name}의 위험 기록") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { back() }) { Text(if (person == null) "닫기" else "뒤로") } },
        dismissButton = {
            if (person != null || error != null) TextButton(onClick = { refresh++ }) { Text("새로고침") }
        },
    )
}

@Composable
private fun RiskHistoryDetail(backend: BackendRepository, event: RiskEventDetail, refresh: Int, guardianView: Boolean) {
    val context = LocalContext.current
    var media by remember(event.id) { mutableStateOf<List<RiskMedia>?>(null) }
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var plannedPoints by remember(uid, event.id) { mutableStateOf(emptyList<GeoPoint>()) }
    var travelledPoints by remember(uid, event.id) { mutableStateOf(emptyList<GeoPoint>()) }
    var savedRoute by remember(event.id) { mutableStateOf<Bitmap?>(null) }
    var points by remember(event.id) { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var loadingRoute by remember(event.id) { mutableStateOf(true) }
    var error by remember(event.id) { mutableStateOf<String?>(null) }
    var playing by remember(event.id) { mutableStateOf<RiskMedia?>(null) }
    var playError by remember(event.id) { mutableStateOf<String?>(null) }

    var mediaError by remember(uid, event.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(uid, event.id, refresh) {
        if (uid == null) return@LaunchedEffect
        while (FirebaseAuth.getInstance().currentUser?.uid == uid) {
            try {
                media = backend.riskMedia(event.id)
                mediaError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if ((failure as? retrofit2.HttpException)?.code() in listOf(401, 403, 404)) {
                    media = emptyList()
                    playing = null
                }
                mediaError = accountErrorMessage(failure)
            }
            delay(3_000)
        }
    }

    LaunchedEffect(uid, event.id, refresh) {
        error = null
        loadingRoute = true
        try {
            val attachments = snapshotFlow { media }.filterNotNull().first()
            if (guardianView && uid != null) {
                val archive = runCatching { GuardianRouteArchive(context, uid, event.sessionId) }.getOrNull()
                if (archive != null) {
                    plannedPoints = archive.read(planned = true)
                    travelledPoints = archive.read(planned = false)
                }
            }
            if (plannedPoints.isNotEmpty() && travelledPoints.isNotEmpty()) return@LaunchedEffect
            savedRoute = withContext(Dispatchers.IO) {
                val snapshot = riskRouteFile(context, event.sessionId, event.id)
                val legacy = riskRouteFile(context, event.sessionId)
                (snapshot?.takeIf { it.exists() } ?: legacy)?.let { BitmapFactory.decodeFile(it.path) }
            }
            if (savedRoute != null) return@LaunchedEffect
            val locations = withContext(Dispatchers.IO) {
                attachments.filter { it.mediaType.equals("sensor", ignoreCase = true) }
                    .sortedBy { it.uploadedAt }
                    .mapNotNull { item ->
                        try {
                            backend.downloadRiskMedia(event.id, item.id).use { body ->
                                val source = body.source()
                                if (source.request(256 * 1024L + 1)) return@use null
                                val report = JSONObject(source.readUtf8())
                                val location = report.optJSONObject("location") ?: return@use null
                                val latitude = location.optDouble("lat")
                                val longitude = location.optDouble("lng")
                                if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return@use null
                                report.optLong("capturedAt") to GeoPoint(latitude, longitude)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }.sortedBy { it.first }.map { it.second }.let { path ->
                        path.filterIndexed { index, point -> index == 0 || point != path[index - 1] }
                    }
            }
            points = locations
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = accountErrorMessage(failure)
        } finally {
            loadingRoute = false
        }
    }

    LaunchedEffect(event.id, playing) {
        val item = playing ?: return@LaunchedEffect
        playError = null
        val file = File.createTempFile("risk-audio-", ".tmp", context.cacheDir)
        var player: MediaPlayer? = null
        try {
            withContext(Dispatchers.IO) {
                backend.downloadRiskMedia(event.id, item.id).use { body ->
                    file.outputStream().use { output ->
                        val input = body.byteStream()
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            check(total <= MaxAudioDownloadBytes) { "오디오 파일 크기가 제한을 초과했습니다." }
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
            player = MediaPlayer()
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener { playing = null }
            player.setOnErrorListener { _, _, _ ->
                playError = "음성을 재생하지 못했습니다."
                playing = null
                true
            }
            player.prepareAsync()
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            playError = "음성을 재생하지 못했습니다."
            playing = null
        } finally {
            player?.release()
            file.delete()
        }
    }

    val routeImage = savedRoute ?: remember(points) { points.takeIf { it.isNotEmpty() }?.let(::riskRouteImage) }
    val recordingName = Regex("^event_${event.id}_rec_([0-9]+)\\.wav$", RegexOption.IGNORE_CASE)
    val audio = media.orEmpty().filter { clip ->
        clip.mediaType.equals("audio", ignoreCase = true) &&
            (clip.fileName?.endsWith("_full.wav", ignoreCase = true) == true ||
                clip.fileName?.let { recordingName.matches(it) } == true)
    }.sortedWith(compareBy<RiskMedia> {
        if (it.fileName?.endsWith("_full.wav", ignoreCase = true) == true) 0L
        else it.fileName?.let { name -> recordingName.matchEntire(name)?.groupValues?.get(1)?.toLongOrNull() } ?: Long.MAX_VALUE
    }.thenBy { it.uploadedAt })
    Column(
        Modifier.heightIn(max = 410.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(formatRiskTimeInKorea(event.detectedAt))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (media == null && mediaError == null) CircularProgressIndicator()
        Text("당시 위치와 이동 경로", style = MaterialTheme.typography.titleSmall)
        if (plannedPoints.isNotEmpty() || travelledPoints.isNotEmpty()) {
            val actual = travelledPoints.ifEmpty { points }
            SafePathKakaoMapView(
                currentLocation = actual.lastOrNull(),
                hasLocationPermission = actual.isNotEmpty(),
                recenterToken = 0,
                showSafetyFacilities = false,
                fitRouteInView = true,
                originPoint = plannedPoints.firstOrNull(),
                destinationPoint = plannedPoints.lastOrNull(),
                routeLineGeoJson = archivedRouteLine(plannedPoints),
                travelledRouteGeoJson = archivedRouteLine(actual),
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
            if (plannedPoints.isNotEmpty()) Text("파란색 · 예정 경로")
            if (actual.isNotEmpty()) Text("빨간색 · 실제 이동 기록")
        } else if (routeImage != null) {
            Image(
                bitmap = routeImage.asImageBitmap(),
                contentDescription = "위험 기록에 저장된 위치를 연결한 경로 이미지",
                modifier = Modifier.fillMaxWidth().aspectRatio(2f),
            )
            Text(when {
                savedRoute != null -> "이 기기에 저장된 귀가 이동 경로"
                points.size == 1 -> "기록된 위치 1곳"
                else -> "파란색은 첫 위치, 빨간색은 마지막 위치"
            })
        } else if (!loadingRoute) {
            Text("표시할 위치 기록이 없습니다.")
        }
        Text("당시 음성", style = MaterialTheme.typography.titleSmall)
        mediaError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (media != null && mediaError == null && audio.isEmpty()) Text("녹음이 아직 등록되지 않았습니다.")
        playError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (audio.isNotEmpty()) {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(audio, key = { it.id }) { clip ->
                    TextButton(onClick = { playing = if (playing == clip) null else clip }) {
                        Text(if (playing == clip) "중지" else "재생 · ${clip.fileName ?: "녹음"}")
                    }
                }
            }
        }
    }
}

private fun riskRouteFile(context: Context, sessionId: String, eventId: Long? = null): File? {
    val safeId = runCatching { java.util.UUID.fromString(sessionId).toString() }.getOrNull() ?: return null
    val name = if (eventId == null) "$safeId.png" else "$safeId-$eventId.png"
    return File(File(context.filesDir, "risk-routes"), name)
}

internal suspend fun saveRiskRouteImage(context: Context, sessionId: String, eventId: Long, points: List<GeoPoint>) {
    if (points.isEmpty()) return
    withContext(Dispatchers.IO) {
        val file = riskRouteFile(context, sessionId, eventId) ?: return@withContext
        if (file.exists()) return@withContext
        file.parentFile?.mkdirs()
        val bitmap = riskRouteImage(points)
        val atomicFile = AtomicFile(file)
        try {
            val output = atomicFile.startWrite()
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                atomicFile.finishWrite(output)
            } catch (error: Exception) {
                atomicFile.failWrite(output)
                throw error
            }
        } finally {
            bitmap.recycle()
        }
    }
}

private fun riskRouteImage(points: List<GeoPoint>): Bitmap {
    val width = 640
    val height = 320
    val padding = 32.0
    val longitudeScale = kotlin.math.cos(Math.toRadians(points.map { it.latitude }.average()))
    val west = points.minOf { it.longitude }
    val north = points.maxOf { it.latitude }
    val spanX = (points.maxOf { it.longitude } - west) * longitudeScale
    val spanY = north - points.minOf { it.latitude }
    val scale = minOf(
        (width - 2 * padding) / spanX.coerceAtLeast(0.000001),
        (height - 2 * padding) / spanY.coerceAtLeast(0.000001),
    )
    val left = (width - spanX * scale) / 2
    val top = (height - spanY * scale) / 2
    fun x(point: GeoPoint) = (left + (point.longitude - west) * longitudeScale * scale).toFloat()
    fun y(point: GeoPoint) = (top + (north - point.latitude) * scale).toFloat()

    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        canvas.drawColor(Color.rgb(241, 247, 252))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 100, 192)
            style = Paint.Style.STROKE
            strokeWidth = 8f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val line = Path().apply {
            moveTo(x(points.first()), y(points.first()))
            points.drop(1).forEach { lineTo(x(it), y(it)) }
        }
        canvas.drawPath(line, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x(points.first()), y(points.first()), 12f, paint)
        if (points.size > 1) {
            paint.color = Color.rgb(198, 46, 52)
            canvas.drawCircle(x(points.last()), y(points.last()), 9f, paint)
        }
    }
}

private fun formatRiskTimeInKorea(value: String): String {
    val utc = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
        isLenient = false
    }
    // The API sends UTC instants. The display omits seconds and fractional seconds.
    val timestamp = runCatching { utc.parse(value.take(19)) }.getOrNull() ?: return "시간 확인 불가"
    return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.KOREA).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Seoul")
    }.format(timestamp)
}
