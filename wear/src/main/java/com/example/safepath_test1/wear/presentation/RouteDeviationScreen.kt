package com.example.safepath_test1.wear.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material.Text

/**
 * W-03 경로 이탈 확인. 폰의 "경로에서 벗어났어요" 화면과 같은 시점에 뜨고, 설명 문장은 빼고 제목·남은 시간·버튼 2개만
 * 보여 준다(384 기준 명세). 남은 시간만큼 주황 링이 12시 방향부터 줄어든다. 답은 폰이 받아 기존대로 처리한다.
 */
@Composable
internal fun RouteDeviationScreen(
    remainingMs: Long,
    totalMs: Long,
    onReroute: () -> Unit,
    onKeepRoute: () -> Unit,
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
                        .background(WatchColors.Surface),
                contentAlignment = Alignment.Center,
            ) {
                ForkIcon(Modifier.size(s.dp(30)))
            }
            Spacer(Modifier.height(s.dp(8)))
            Text(
                text = "경로를 벗어났어요",
                color = Color.White,
                fontSize = s.sp(24),
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Spacer(Modifier.height(s.dp(8)))
            Text(
                text = "응답까지 ${seconds}초",
                color = WatchColors.Warning,
                fontSize = s.sp(15),
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = s.dp(214)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DeviationButton(
                label = "경로 다시 찾기",
                width = s.dp(220),
                height = s.dp(54),
                fill = WatchColors.Route,
                textColor = WatchColors.Bg,
                fontSizeSp = 17,
                weight = FontWeight.ExtraBold,
                onClick = onReroute,
            )
            Spacer(Modifier.height(s.dp(10)))
            DeviationButton(
                label = "원래 경로로 갈게요",
                width = s.dp(220),
                height = s.dp(50),
                fill = null,
                textColor = Color.White,
                fontSizeSp = 15,
                weight = FontWeight.Bold,
                onClick = onKeepRoute,
            )
        }
    }
}

/** 명세의 알약형 버튼. [fill]이 없으면 테두리(1.5, #5E7A8C)만 그린다. */
@Composable
private fun DeviationButton(
    label: String,
    width: Dp,
    height: Dp,
    fill: Color?,
    textColor: Color,
    fontSizeSp: Int,
    weight: FontWeight,
    onClick: () -> Unit,
) {
    val s = rememberWatchScale()
    val shape = RoundedCornerShape(50)
    val base = Modifier.size(width = width, height = height).clip(shape)
    val styled =
        if (fill != null) {
            base.background(fill)
        } else {
            base.border(s.dp(1.5f), WatchColors.Outline, shape)
        }
    Box(modifier = styled.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(
            text = label,
            color = textColor,
            fontSize = s.sp(fontSizeSp),
            fontWeight = weight,
            maxLines = 1,
        )
    }
}

/** 갈림길 아이콘(명세: 30, 선 2.4, #5FA8D3). 원래 경로는 실선, 벗어난 쪽 가지는 점선으로 그린다. */
@Composable
private fun ForkIcon(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val k = size.minDimension / 30f
        val width = 2.4f * k
        val color = WatchColors.Route
        val fork = Offset(15f * k, 15f * k)
        // 줄기와 원래 경로(왼쪽 위): 실선.
        drawLine(color, Offset(15f * k, 27f * k), fork, width, StrokeCap.Round)
        drawLine(color, fork, Offset(8f * k, 5f * k), width, StrokeCap.Round)
        drawLine(color, Offset(8f * k, 5f * k), Offset(5f * k, 9f * k), width, StrokeCap.Round)
        drawLine(color, Offset(8f * k, 5f * k), Offset(12f * k, 7f * k), width, StrokeCap.Round)
        // 벗어난 쪽(오른쪽 위): 점선.
        drawLine(
            color = color,
            start = fork,
            end = Offset(23f * k, 5f * k),
            strokeWidth = width,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f * k, 3f * k)),
        )
    }
}
