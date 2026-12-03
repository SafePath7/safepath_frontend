package com.example.safepath_test1.ui.profile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.safepath_test1.ui.guardian.readGuardians
import com.example.safepath_test1.ui.settings.SettingsScreen
import com.example.safepath_test1.ui.theme.*
import com.google.firebase.auth.FirebaseAuth
import com.google.android.gms.wearable.Wearable
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.AccountProfile
import com.example.safepath_test1.api.accountErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
internal fun ProfileDetectionSettings(hasLocationPermission: Boolean, onSettingsClick: () -> Unit) {
    var showJourneySettings by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = Color.White,
        border = androidx.compose.foundation.BorderStroke(1.dp, AppBorder),
    ) {
        ProfileAction("귀가 설정") { showJourneySettings = true }
    }
    if (showJourneySettings) AlertDialog(
        onDismissRequest = { showJourneySettings = false },
        title = { Text("귀가 설정") },
        confirmButton = { TextButton(onClick = { showJourneySettings = false }) { Text("완료") } },
        text = {
            Column {
                ProfileSetting("즐겨찾는 장소", "홈에서 관리")
                HorizontalDivider(Modifier.padding(start = 16.dp), color = AppBorder)
                ProfileSetting(
                    "앱 권한",
                    if (hasLocationPermission) "위치 ›" else "허용된 권한 없음 ›",
                    valueColor = if (hasLocationPermission) SafeGreen else TextMuted,
                ) {
                    showJourneySettings = false
                    onSettingsClick()
                }
            }
        },
    )
    WatchConnectionCard()
}

private enum class WatchConnectionStatus(val label: String) {
    Checking("확인 중"),
    Connected("연결됨"),
    Disconnected("연결 안 됨"),
    Unavailable("연결 상태 확인 불가"),
}

@Composable
private fun WatchConnectionCard() {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf(WatchConnectionStatus.Checking) }

    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (currentCoroutineContext().isActive) {
                status = try {
                    val nodes = Wearable.getNodeClient(context).connectedNodes.await()
                    if (nodes.isEmpty()) WatchConnectionStatus.Disconnected else WatchConnectionStatus.Connected
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    WatchConnectionStatus.Unavailable
                }
                delay(5_000L)
            }
        }
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        ProfileSetting(
            title = "워치 연결",
            value = status.label,
            valueColor = if (status == WatchConnectionStatus.Connected) SafeGreen else TextMuted,
        )
    }
}
