package com.example.safepath_test1.wear.presentation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.example.safepath_test1.wear.state.ALERT_SCREEN_MS
import com.example.safepath_test1.wear.state.RiskCause
import com.example.safepath_test1.wear.state.SosDelivery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// W-02 화면 3종(안전 / 확인 질문 / 위험상황). 색·크기·위치는 팀 UI 명세서의 384dp 원형 기준을
// WatchScale로 화면 크기에 맞게 줄여 쓴다. 링은 W-01과 같은 WatchRing을 쓴다.

/** 방패 + 체크 아이콘. 선 색은 안전 초록. */
@Composable
private fun ShieldIcon(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.09f
        val shield =
            Path().apply {
                moveTo(w * 0.5f, 0f)
                lineTo(w, h * 0.18f)
                lineTo(w, h * 0.5f)
                cubicTo(w, h * 0.78f, w * 0.75f, h * 0.92f, w * 0.5f, h)
                cubicTo(w * 0.25f, h * 0.92f, 0f, h * 0.78f, 0f, h * 0.5f)
                lineTo(0f, h * 0.18f)
                close()
            }
        drawPath(
            shield,
            WatchColors.Success,
            style = Stroke(width = strokeWidth, join = StrokeJoin.Round),
        )
        val check =
            Path().apply {
                moveTo(w * 0.3f, h * 0.52f)
                lineTo(w * 0.45f, h * 0.66f)
                lineTo(w * 0.72f, h * 0.38f)
            }
        drawPath(
            check,
            WatchColors.Success,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** 삼각형 경고 아이콘. */
@Composable
private fun WarningIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.1f
        val triangle =
            Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                lineTo(w * 0.96f, h * 0.9f)
                lineTo(w * 0.04f, h * 0.9f)
                close()
            }
        drawPath(triangle, color, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        drawLine(
            color,
            Offset(w * 0.5f, h * 0.38f),
            Offset(w * 0.5f, h * 0.62f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawCircle(color, radius = strokeWidth * 0.7f, center = Offset(w * 0.5f, h * 0.76f))
    }
}

/** 확인 질문의 알약 버튼. 명세: 높이 60. 작은 화면에서도 누를 수 있게 최소 크기를 둔다. */
@Composable
private fun ActionPill(label: String, color: Color, onClick: () -> Unit) {
    val s = rememberWatchScale()
    Box(
        modifier =
            Modifier.size(width = s.dpAtLeast(138, 70.dp), height = s.dpAtLeast(60, 34.dp))
                .clip(RoundedCornerShape(50))
                .background(color)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = s.sp(16),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * W-02 안전 상태. 길안내 화면 옆 페이지로, 특별한 안내가 없을 때 "안전하게 이동 중"을 보여준다.
 * 링은 초록으로 가득. 보호자 인원수는 앱/백엔드 연동 전이라 문구에서 뺐다.
 *
 * 방패 원을 길게 누르면 폰의 질문(RISK_CHECK) 없이 확인 질문 화면을 띄운다. 화면을 확인하려고 남겨 둔 테스트용
 * 진입점이고, 디버그 빌드에서만 동작한다.
 */
@Composable
internal fun MovingStatusPage(onShieldLongPress: () -> Unit) {
    val s = rememberWatchScale()
    // 테스트용 조작은 개발 중 빌드에서만 연다. 배포 빌드에서는 방패를 길게 눌러도 확인 질문이 뜨지 않는다.
    val testTriggerEnabled = rememberIsDebuggable()
    WatchScreenScaffold(ringProgress = 1f, ringColor = WatchColors.Success) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(54)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier.size(s.dp(76))
                        .clip(CircleShape)
                        .background(WatchColors.SafeIconBg)
                        .then(
                            if (testTriggerEnabled) {
                                Modifier.pointerInput(Unit) {
                                    detectTapGestures(onLongPress = { onShieldLongPress() })
                                }
                            } else {
                                Modifier
                            }
                        ),
                contentAlignment = Alignment.Center,
            ) {
                ShieldIcon(Modifier.size(s.dp(38)))
            }
            Spacer(Modifier.height(s.dp(10)))
            Text(
                text = "안전하게 이동 중",
                color = Color.White,
                fontSize = s.sp(22),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = "보호자가 함께 보고 있어요",
                color = WatchColors.TextSub,
                fontSize = s.sp(13),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Spacer(Modifier.height(s.dp(10)))
            Row(horizontalArrangement = Arrangement.spacedBy(s.dp(5))) {
                listOf("음성", "소리", "움직임", "경로").forEach { DetectionChip(it) }
            }
        }
    }
}

/**
 * W-02 확인 질문. 남은 시간만큼 주황 링이 줄어들고, 0이 되면 [onHelp]과 같은 처리를 한다(호출 측).
 * 제목 아래에는 위험 원인([cause])을 보여 준다. 원인을 모르면 일반 문구를 쓴다.
 */
@Composable
internal fun CheckInScreen(
    remainingMs: Long,
    totalMs: Long,
    cause: RiskCause?,
    onOkay: () -> Unit,
    onHelp: () -> Unit,
) {
    val s = rememberWatchScale()
    val seconds = ((remainingMs + 999) / 1000).coerceAtLeast(0)
    WatchScreenScaffold(
        ringProgress = remainingMs.toFloat() / totalMs,
        ringColor = WatchColors.Warning,
        background = WatchColors.Bg,
    ) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(56)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier.size(s.dp(56))
                        .clip(RoundedCornerShape(s.dp(16)))
                        .background(WatchColors.WarningIconBg),
                contentAlignment = Alignment.Center,
            ) {
                WarningIcon(WatchColors.Warning, Modifier.size(s.dp(30)))
            }
            Spacer(Modifier.height(s.dp(6)))
            Text(
                text = "괜찮으신가요?",
                color = Color.White,
                fontSize = s.sp(27),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = checkInCauseText(cause),
                color = WatchColors.TextSub,
                fontSize = s.sp(13),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = "${seconds}초 후 보호자에게 알려요",
                color = WatchColors.Warning,
                fontSize = s.sp(14),
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(240)),
            horizontalArrangement = Arrangement.spacedBy(s.dp(10)),
        ) {
            ActionPill("괜찮아요", WatchColors.Success, onOkay)
            ActionPill("도움 요청", WatchColors.Danger, onHelp)
        }
    }
}

/**
 * SOS 확인. 폰의 "보호자에게 SOS를 보낼까요?" 창과 같은 질문을 워치 크기로 보여 준다(설명 문장은 뺐다).
 * 워치 SOS 버튼을 누르거나 폰에서 SOS 확인 창이 열리면 뜨고, 어느 쪽에서 눌러도 서버 발송은 폰이 한 번만 한다.
 * 폰의 발송이 실패해 다시 물을 때는 [failed]로 "보내지 못했어요"를 함께 보여 준다.
 */
@Composable
internal fun SosConfirmScreen(
    failed: Boolean,
    onCancel: () -> Unit,
    onSend: () -> Unit,
) {
    val s = rememberWatchScale()
    WatchScreenScaffold(
        ringProgress = 1f,
        ringColor = WatchColors.Danger,
        background = WatchColors.Bg,
    ) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(56)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier.size(s.dp(56))
                        .clip(RoundedCornerShape(s.dp(16)))
                        .background(WatchColors.Danger.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                WarningIcon(WatchColors.Danger, Modifier.size(s.dp(30)))
            }
            Spacer(Modifier.height(s.dp(6)))
            Text(
                text = "보호자에게\nSOS를 보낼까요?",
                color = Color.White,
                fontSize = s.sp(22),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            if (failed) {
                Text(
                    text = "보내지 못했어요. 다시 시도해 주세요",
                    color = WatchColors.Warning,
                    fontSize = s.sp(13),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(240)),
            horizontalArrangement = Arrangement.spacedBy(s.dp(10)),
        ) {
            ActionPill("취소", WatchColors.Surface, onCancel)
            ActionPill("SOS 전송", WatchColors.Danger, onSend)
        }
    }
}

/**
 * W-02 위험상황. 도움 요청 버튼, SOS 전송, 확인 질문 시간 초과 중 하나로 표시된다.
 *
 * SOS 전송은 폰이 서버로 보낸 결과를, 도움 요청·시간 초과는 폰의 답장(SOS_ACK)을 보고 [delivery]를 바꾼다:
 * 보내는 중(폰 응답 대기), 전달됨(폰이 보냈거나 받았다고 응답), 연결 안 됨(보낼 때 연결된 폰이 없었음, 연결되면 자동으로 넘어감).
 * 명세대로 해제는 휴대폰에서 하고,
 * 폰이 보낸 해제 신호를 워치가 받으면 위험상황이 풀려 평소 화면으로 돌아간다(AlertEffects).
 * "휴대폰에서 해제" 버튼을 길게 누르면 [onTestRelease]로 워치 화면에서만 해제를 흉내 낼 수 있다. 폰 없이 화면을
 * 확인하려고 남겨 둔 테스트용 진입점이다.
 *
 * 이 화면은 [remainingMs]([ALERT_SCREEN_MS] 중 남은 시간) 동안 흰 테두리가 줄어들며 보이고, 다 되면 호출 측이
 * 길안내 화면으로 돌려보낸다(위험상황은 해제될 때까지 이어진다).
 */
@Composable
internal fun GuardianAlertedScreen(
    requestedAt: Long,
    delivery: SosDelivery,
    remainingMs: Long,
    onTestRelease: () -> Unit,
) {
    val s = rememberWatchScale()
    // 앱을 다시 열어 중간부터 보이더라도 남은 비율에서 시작해 0까지 일정한 속도로 줄인다.
    val ring = remember(requestedAt) { Animatable(remainingMs.toFloat() / ALERT_SCREEN_MS) }
    LaunchedEffect(requestedAt) {
        ring.animateTo(0f, tween(durationMillis = remainingMs.toInt(), easing = LinearEasing))
    }
    val time =
        remember(requestedAt) {
            SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(requestedAt))
        }
    val (title, detail) =
        when (delivery) {
            SosDelivery.Sending -> "보호자에게 알리는 중" to "휴대폰으로 보내고 있어요"
            SosDelivery.Delivered -> "보호자에게 알렸어요" to "휴대폰으로 긴급 알림을 보냈어요"
            SosDelivery.NotConnected -> "아직 전달되지 않았어요" to "휴대폰과 연결되면 자동으로 보내요"
        }
    val buttonShape = RoundedCornerShape(50)
    WatchScreenScaffold(
        ringProgress = ring.value,
        ringColor = Color.White,
        background = WatchColors.DangerBg,
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.TopCenter)
                    .offset(y = s.dp(56))
                    .widthIn(max = s.dp(330)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier.size(s.dp(64))
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                WarningIcon(Color.White, Modifier.size(s.dp(34)))
            }
            Spacer(Modifier.height(s.dp(8)))
            Text(
                text = title,
                color = Color.White,
                fontSize = s.sp(24),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = detail,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = s.sp(13),
                textAlign = TextAlign.Center,
            )
            Text(
                text = "요청 $time",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = s.sp(12),
                textAlign = TextAlign.Center,
            )
        }
        Box(
            modifier =
                Modifier.align(Alignment.TopCenter)
                    .offset(y = s.dp(250))
                    .size(width = s.dpAtLeast(160, 96.dp), height = s.dpAtLeast(52, 32.dp))
                    .clip(buttonShape)
                    .border(s.dp(2), Color.White, buttonShape)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { onTestRelease() }) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "휴대폰에서 해제",
                color = Color.White,
                fontSize = s.sp(15),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** 확인 질문 화면의 원인 문구. 음성·소리는 "위험 음성", 움직임은 "큰 충격"으로 묶어 보여 준다. */
private fun checkInCauseText(cause: RiskCause?): String =
    when (cause) {
        RiskCause.Voice -> "위험 음성이 감지됐어요"
        RiskCause.Impact -> "큰 충격이 감지됐어요"
        null -> "위험 상황이 감지됐어요"
    }
