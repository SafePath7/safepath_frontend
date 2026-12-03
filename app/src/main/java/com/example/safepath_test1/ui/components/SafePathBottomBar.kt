package com.example.safepath_test1.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.safepath_test1.ui.SafePathTab
import com.example.safepath_test1.ui.theme.SafeBlue
import com.example.safepath_test1.ui.theme.TextMuted

internal val FloatingBottomBarHeight = 68.dp

val FloatingPanelShape = RoundedCornerShape(22.dp)

@Composable
fun SafePathBottomBar(
    selectedTab: SafePathTab,
    onTabSelected: (SafePathTab) -> Unit,
    modifier: Modifier = Modifier,
    trailingButton: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth(if (trailingButton == null) .7f else 1f)
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
            .then(if (trailingButton == null) Modifier else Modifier.padding(horizontal = 16.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = (if (trailingButton == null) Modifier.fillMaxWidth() else Modifier.weight(1f))
                .border(1.dp, Color.Black.copy(alpha = .14f), RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            color = Color.White,
            shadowElevation = 0.dp,
        ) {
            Row(Modifier.height(FloatingBottomBarHeight).padding(6.dp).selectableGroup()) {
                SafePathTab.entries.filter { it != SafePathTab.Guardian }.forEach { tab ->
                    val selected = tab == selectedTab ||
                        (tab == SafePathTab.Friends && selectedTab == SafePathTab.Guardian)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (selected) SafeBlue.copy(alpha = .10f) else Color.Transparent)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onTabSelected(tab) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        Icon(tab.icon, contentDescription = null, modifier = Modifier.size(24.dp),
                            tint = if (selected) SafeBlue else TextMuted)
                        Text(tab.label, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = if (selected) SafeBlue else Color(0xFF4F6571))
                    }
                }
            }
        }
        trailingButton?.invoke()
    }
}
