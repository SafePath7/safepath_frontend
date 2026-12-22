package com.example.safepath_test1.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.safepath_test1.ui.theme.AppBackground
import com.example.safepath_test1.ui.theme.SafeBlue

@Composable
internal fun RouteDeviationScreen(
    remainingSeconds: Int,
    onRetryTimeout: () -> Unit,
    onDismissAfterError: () -> Unit = {},
    sending: Boolean,
    error: String?,
    onReroute: () -> Unit,
    onKeepRoute: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = AppBackground) {
            Box(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.AltRoute, null, Modifier.size(40.dp), tint = SafeBlue)
                        }
                    }
                    Text(
                        "경로에서 벗어났어요",
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "경로를 다시 찾거나, 원래 경로로 돌아갈 수 있어요.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        if (remainingSeconds > 0) "응답까지 ${remainingSeconds}초" else "응답 시간이 지났어요",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onReroute,
                            enabled = !sending && remainingSeconds > 0,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Text("경로 다시 찾기") }
                        OutlinedButton(
                            onClick = onKeepRoute,
                            enabled = !sending && remainingSeconds > 0,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Text("실수예요, 원래 경로로 돌아갈게요") }
                        if (sending) LinearProgressIndicator(Modifier.fillMaxWidth())
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (remainingSeconds == 0 && error != null && !sending) {
                            Button(onClick = onRetryTimeout, modifier = Modifier.fillMaxWidth()) {
                                Text("무응답 전송 다시 시도")
                            }
                            OutlinedButton(onClick = onDismissAfterError, modifier = Modifier.fillMaxWidth()) {
                                Text("닫기")
                            }
                        }
                    }
                }
            }
        }
    }
}
