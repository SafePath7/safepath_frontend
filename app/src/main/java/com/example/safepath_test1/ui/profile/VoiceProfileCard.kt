package com.example.safepath_test1.ui.profile

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.safepath_test1.R
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.checkedAccountBaseUrl
import com.example.safepath_test1.BuildConfig
import com.example.safepath_test1.ui.theme.TextMuted
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

private const val RecordingSeconds = 10

@Composable
internal fun VoiceProfileCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember(context) { BackendRepository(context) }
    var registered by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var recordingStartedAt by remember { mutableLongStateOf(0L) }
    var secondsLeft by remember { mutableIntStateOf(RecordingSeconds) }
    var deleteDialog by remember { mutableStateOf(false) }
    var recordingDialog by remember { mutableStateOf(false) }

    fun startRecording() {
        try {
            val file = File.createTempFile("voice_profile_", ".m4a", context.cacheDir)
            val next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            try {
                next.setAudioSource(MediaRecorder.AudioSource.MIC)
                next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                next.setAudioSamplingRate(16000)
                next.setAudioEncodingBitRate(64000)
                next.setOutputFile(file.absolutePath)
                next.prepare()
                next.start()
                recordingFile = file
                recordingStartedAt = SystemClock.elapsedRealtime()
                secondsLeft = RecordingSeconds
                recorder = next
                message = null
            } catch (error: Exception) {
                next.release()
                file.delete()
                throw error
            }
        } catch (_: Exception) {
            message = "녹음을 시작하지 못했습니다. 마이크 권한을 확인해 주세요."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!recordingDialog) return@rememberLauncherForActivityResult
        if (granted) startRecording() else message = "목소리 등록에는 마이크 권한이 필요합니다."
    }
    DisposableEffect(Unit) {
        onDispose {
            recorder?.run { runCatching { stop() }; release() }
            recordingFile?.delete()
        }
    }
    LaunchedEffect(Unit) {
        try {
            registered = backend.voiceProfile().registered
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { message = "등록 상태를 확인하지 못했습니다." }
    }

    LaunchedEffect(recorder) {
        val active = recorder ?: return@LaunchedEffect
        val deadline = recordingStartedAt + RecordingSeconds * 1000L
        var remaining = deadline - SystemClock.elapsedRealtime()
        while (remaining > 0) {
            secondsLeft = ((remaining + 999) / 1000).toInt()
            delay((remaining - 1) % 1000 + 1)
            remaining = deadline - SystemClock.elapsedRealtime()
        }
        val file = recordingFile
        val stopped = runCatching { active.stop() }.isSuccess
        active.release()
        recorder = null
        if (!stopped || file == null) {
            file?.delete()
            recordingFile = null
            message = "녹음을 저장하지 못했습니다. 다시 시도해 주세요."
        } else {
            recordingDialog = false
            busy = true
            scope.launch {
                try {
                    val base = checkedAccountBaseUrl(context.getString(R.string.safepath_ai_base_url), BuildConfig.DEBUG)
                    val user = FirebaseAuth.getInstance().currentUser ?: error("로그인이 필요합니다.")
                    val token = user.getIdToken(false).await().token ?: error("로그인을 확인해 주세요.")
                    val result = withContext(Dispatchers.IO) {
                        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                            .addFormDataPart("file", "voice.m4a", RequestBody.create(MediaType.parse("audio/mp4"), file)).build()
                        val request = Request.Builder().url(base.trimEnd('/') + "/api/ai/voice-profiles")
                            .header("Authorization", "Bearer $token").post(body).build()
                        OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                            val json = response.body()?.string().orEmpty()
                            if (!response.isSuccessful) error("등록 실패 (서버 응답 ${response.code()}). 녹음을 확인하고 다시 시도해 주세요.")
                            JSONObject(json).optString("saved_to")
                        }
                    }
                    check(FirebaseAuth.getInstance().currentUser?.uid == user.uid) { "로그인 계정이 변경되었습니다." }
                    check(result == "backend:created" || result == "backend:updated") { "서버에 목소리 정보가 저장되지 않았습니다." }
                    registered = true
                    message = "목소리 정보가 저장되었습니다."
                } catch (error: CancellationException) { throw error }
                catch (error: Exception) { message = error.message ?: "등록하지 못했습니다." }
                finally { file.delete(); recordingFile = null; busy = false }
            }
        }
    }

    Surface(
        color = Color.White,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(46.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("내 목소리", style = MaterialTheme.typography.titleMedium)
                    Text(
                when (registered) {
                    true -> "목소리 정보가 등록되어 있어요."
                    false -> "등록된 목소리 정보가 없어요."
                    null -> "등록 상태를 확인하고 있어요."
                },
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Text("녹음은 AI 분석을 거쳐 서버에 저장됩니다.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(modifier = Modifier.weight(1f), enabled = !busy, onClick = { message = null; recordingDialog = true }) {
                    Text(if (registered == true) "다시 녹음" else "녹음하기")
                }
                if (registered == true) {
                    TextButton(enabled = !busy, onClick = { deleteDialog = true }) { Text("삭제") }
                }
            }
        }
    }
    if (recordingDialog) AlertDialog(
        onDismissRequest = { if (recorder == null) recordingDialog = false },
        shape = RoundedCornerShape(28.dp),
        containerColor = Color(0xFFF8F9FD),
        title = { Text("목소리 등록", style = MaterialTheme.typography.headlineSmall) },
        text = {
            val transition = rememberInfiniteTransition(label = "voice")
            val pulse by transition.animateFloat(
                initialValue = 0.65f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "pulse",
            )
            val progress by animateFloatAsState(
                targetValue = 1f - secondsLeft.toFloat() / RecordingSeconds,
                animationSpec = tween(350),
                label = "recordingProgress",
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(54.dp)) {
                    listOf(18, 30, 44, 30, 18).forEachIndexed { index, height ->
                        Box(Modifier.width(7.dp).height((height * if (recorder != null) { if (index % 2 == 0) pulse else 1.65f - pulse } else 0.5f).dp)
                            .background(Brush.verticalGradient(listOf(Color(0xFF806CFF), Color(0xFF53CFEA))), CircleShape))
                    }
                }
                Text(if (recorder != null) "녹음 중 · ${secondsLeft}초 남음" else "아래 문장을 읽어 주세요", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Surface(color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "안녕하세요, 오늘도 안전하게 집으로 돌아가고 있어요.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                if (recorder != null) LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("10초 동안 평소 말하듯 읽어 주세요. 녹음은 자동으로 끝나요.", color = TextMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
                Button(enabled = !busy && recorder == null, onClick = {
                    val active = recorder
                    if (active == null) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startRecording()
                        } else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }) { Text(if (recorder != null) "녹음 중" else "녹음 시작") }
        },
        dismissButton = {
            TextButton(onClick = {
                recorder?.let { active -> runCatching { active.stop() }; active.release() }
                recorder = null
                recordingFile?.delete()
                recordingFile = null
                recordingDialog = false
                message = null
            }) { Text("취소") }
        },
    )
    if (deleteDialog) AlertDialog(
        onDismissRequest = { deleteDialog = false },
        title = { Text("목소리 정보를 삭제할까요?") },
        confirmButton = {
            TextButton(onClick = {
                deleteDialog = false
                busy = true
                scope.launch {
                    try {
                        backend.deleteVoiceProfile()
                        registered = false
                        message = "목소리 정보를 삭제했습니다."
                    } catch (error: CancellationException) { throw error }
                    catch (_: Exception) { message = "삭제하지 못했습니다. 다시 시도해 주세요." }
                    finally { busy = false }
                }
            }) { Text("삭제") }
        },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("취소") } },
    )
}
