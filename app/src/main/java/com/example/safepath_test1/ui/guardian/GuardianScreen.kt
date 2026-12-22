package com.example.safepath_test1.ui.guardian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.safepath_test1.friends.readServerGuardians
import com.example.safepath_test1.ui.components.PageHeader
import com.example.safepath_test1.ui.theme.*
import kotlinx.coroutines.delay

data class GuardianItem(
    val id: String,
    val name: String,
    val relationship: String,
    val phone: String,
)

@Composable
private fun EmptyPanel(message: String) {
    Surface(
        color = FieldBg,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            message,
            color = TextMuted,
            modifier = Modifier.padding(20.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
fun DepartureScreen(
    destination: String,
    routeTitle: String,
    distance: String,
    onBack: () -> Unit,
    journeyActive: Boolean,
    journeyPending: Boolean,
    onJourneyStart: (List<String>, String, Boolean) -> Unit,
    onJourneyEnd: () -> Unit,
    route: com.example.safepath_test1.location.RouteResult? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
    var guardians by remember(uid) { mutableStateOf(readServerGuardians(context)) }
    LaunchedEffect(uid) {
        val activeUid = uid ?: return@LaunchedEffect
        try {
            val profile = com.example.safepath_test1.api.AccountRepository(context).profile()
            val rows = com.example.safepath_test1.api.BackendRepository(context).guardians()
            if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == activeUid) {
                val fresh = rows.filter {
                    it.userId == profile.userId && it.status == "ACCEPTED" && it.canViewLocation
                }.map { GuardianItem(it.id.toString(), it.guardianName, "보호자", "") }
                com.example.safepath_test1.friends.cacheServerGuardians(context, activeUid, fresh)
                guardians = fresh
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Fall back to cached guardians when offline.
        }
    }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    val hasRecordAudioInitially = remember(context) {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    var phoneVoiceEnabled by rememberSaveable { mutableStateOf(hasRecordAudioInitially) }
    val microphonePermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> phoneVoiceEnabled = granted }

    var pin by remember { mutableStateOf("") }
    var useBiometric by remember { mutableStateOf(com.example.safepath_test1.session.BiometricSessionSigner.isAvailable(context)) }
    var authenticating by remember { mutableStateOf(false) }
    var authenticationCancellation by remember { mutableStateOf<android.os.CancellationSignal?>(null) }
    val authenticationScopeActive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) {
        onDispose {
            authenticationScopeActive.set(false)
            authenticationCancellation?.cancel()
        }
    }
    BackHandler(onBack = onBack)
    Column(
        modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .imePadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                Text("출발 준비", style = MaterialTheme.typography.titleLarge)
            }
            Surface(color = FieldBg, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(destination, fontWeight = FontWeight.Bold)
                    Text("$routeTitle · $distance", color = TextMuted)
                    Text(
                        route?.let { "약 ${kotlin.math.ceil(com.example.safepath_test1.location.NavigationRepository.travelSeconds(it) / 60).toInt()}분 · 시설지표 ${String.format(java.util.Locale.KOREA, "%.1f", it.safetyFacilityScore)}" } ?: "경로 정보 없음",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("함께 지켜줄 보호자", fontWeight = FontWeight.Bold)
                Text("${selected.size}명 선택됨", color = SafeBlue)
            }
            if (guardians.isEmpty()) EmptyPanel("친구 탭에서 보호자 연결을 먼저 확인해 주세요.")
            guardians.forEach { friend ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable {
                        selected =
                            if (friend.id in selected) selected - friend.id
                            else selected + friend.id
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Person,
                        null,
                        tint = SkyBlue,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(friend.name, fontWeight = FontWeight.Bold)
                        Text(friend.relationship, color = TextMuted)
                    }
                    Checkbox(
                        friend.id in selected,
                        onCheckedChange = { checked ->
                            selected = if (checked) selected + friend.id else selected - friend.id
                        },
                    )
                }
            }
            if (com.example.safepath_test1.session.BiometricSessionSigner.isAvailable(context)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("생체인증 사용", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Switch(checked = useBiometric, onCheckedChange = { useBiometric = it })
                }
            }
            if (useBiometric) {
                Text("시작과 종료 시 생체인증을 사용합니다.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
            Text("종료 비밀번호", fontWeight = FontWeight.Bold)
            Text(
                "종료에 사용할 숫자 4자리입니다. 비밀번호는 화면에 저장하지 않습니다.",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            // 실제 입력 필드는 숨기고 네 칸의 점만 그려 비밀번호 노출을 막는다.
            BasicTextField(
                value = pin,
                onValueChange = { pin = it.filter { char -> char in '0'..'9' }.take(4) },
                singleLine = true,
                textStyle = TextStyle(color = Color.Transparent),
                cursorBrush = SolidColor(Color.Transparent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(4) { index ->
                                Surface(
                                    Modifier.weight(1f).height(56.dp),
                                    color = FieldBg,
                                    shape = RoundedCornerShape(12.dp),
                                    border =
                                        if (pin.length == index) BorderStroke(1.dp, SafeBlue)
                                        else BorderStroke(1.dp, AppBorder),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            if (index < pin.length) "●" else "",
                                            color = TextMain,
                                            fontSize = 20.sp,
                                        )
                                    }
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(56.dp).alpha(0f)) { inner() }
                    }
                },
            )
            }
            Text(
                "종료 인증은 이 기기에서 확인합니다.",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            Surface(color = FieldBg, shape = MaterialTheme.shapes.medium) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("휴대폰 음성 감지", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "안전귀가 중 마이크 음성을 AI 서버로 보내 구조 요청을 감지해요.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = phoneVoiceEnabled,
                        enabled = !journeyPending && !authenticating,
                        onCheckedChange = { enabled ->
                            if (enabled && androidx.core.content.ContextCompat.checkSelfPermission(
                                    context, android.Manifest.permission.RECORD_AUDIO,
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
                            } else {
                                phoneVoiceEnabled = enabled
                            }
                        },
                    )
                }
            }

        }
        Button(
            shape = MaterialTheme.shapes.small,
            onClick = {
                val request = com.example.safepath_test1.session.SessionStartRequest(
                    routeId = route?.geoJsonLineString?.let { geometry ->
                        java.security.MessageDigest.getInstance("SHA-256").digest(geometry.toByteArray()).joinToString("") { "%02x".format(it) }
                    }.orEmpty(),
                    guardianIds = selected.toList(), endPassword = pin,
                    useBiometric = useBiometric,
                )
                val message = request.validationError()
                if (message != null) android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                else if (phoneVoiceEnabled && androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.RECORD_AUDIO,
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
                } else {
                    val client = com.example.safepath_test1.session.JourneyEndAuth
                    client.biometricKeyAlias?.let { runCatching { com.example.safepath_test1.session.BiometricSessionSigner.deleteKey(it) } }
                    client.biometricKeyAlias = null
                    val names = selected.toList()
                    val activity = context.findDepartureActivity()
                    if (useBiometric && activity != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        val alias = runCatching { com.example.safepath_test1.session.BiometricSessionSigner.createKey(context).keyAlias }.getOrNull()
                        if (alias == null) {
                            useBiometric = false
                            android.widget.Toast.makeText(context, "생체인증을 사용할 수 없어 종료 비밀번호로 진행해 주세요.", android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            authenticating = true
                            val challenge = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
                            authenticationCancellation = com.example.safepath_test1.session.BiometricSessionSigner.signChallenge(
                                activity,
                                alias,
                                challenge,
                                onSigned = {
                                    if (authenticationScopeActive.get()) {
                                        authenticating = false; client.biometricKeyAlias = alias; onJourneyStart(names, pin, phoneVoiceEnabled)
                                    } else runCatching { com.example.safepath_test1.session.BiometricSessionSigner.deleteKey(alias) }
                                },
                                onFallback = {
                                    runCatching { com.example.safepath_test1.session.BiometricSessionSigner.deleteKey(alias) }
                                    if (authenticationScopeActive.get()) {
                                        authenticating = false
                                        useBiometric = false
                                        android.widget.Toast.makeText(context, "종료 비밀번호로 진행할 수 있어요.", android.widget.Toast.LENGTH_LONG).show()
                                    }
                                },
                                onCancel = {
                                    runCatching { com.example.safepath_test1.session.BiometricSessionSigner.deleteKey(alias) }
                                    if (authenticationScopeActive.get()) {
                                        authenticating = false
                                    }
                                },
                            )
                        }
                    } else onJourneyStart(names, pin, phoneVoiceEnabled)
                }
            },
            enabled = !journeyActive && !journeyPending && !authenticating && route != null && selected.isNotEmpty() && (useBiometric || pin.length == 4),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text(if (journeyPending) "연결 중..." else "안전귀가 시작")
        }
    }
}

private tailrec fun android.content.Context.findDepartureActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findDepartureActivity()
    else -> null
}
