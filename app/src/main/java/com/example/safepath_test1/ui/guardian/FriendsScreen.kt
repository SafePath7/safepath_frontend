package com.example.safepath_test1.ui.guardian

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.safepath_test1.api.GuardianRegistration
import com.example.safepath_test1.friends.GuardianInviteLink
import com.example.safepath_test1.friends.parseGuardianInvite
import com.example.safepath_test1.friends.shareFriendInvite
import com.example.safepath_test1.ui.theme.SafeGreen
import kotlinx.coroutines.delay

@Composable
internal fun FriendsScreen(modifier: Modifier, onMonitor: () -> Unit) {
    val context = LocalContext.current
    val model: BackendGuardianViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val invite by GuardianInviteLink.code.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var inviteInput by rememberSaveable { mutableStateOf("") }
    var showInvite by rememberSaveable { mutableStateOf(false) }
    var showRequests by rememberSaveable { mutableStateOf(false) }
    var disconnectId by rememberSaveable { mutableStateOf<Long?>(null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, model) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.refreshFriends()
                delay(15_000)
            }
        }
    }
    LaunchedEffect(invite) {
        invite?.let { code ->
            inviteInput = code
            showInvite = true
        }
    }
    LaunchedEffect(state.inviteCode) {
        state.inviteCode?.let { code ->
            model.consumeInvite()
            shareFriendInvite(context, code)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }
    LaunchedEffect(state.acceptedInvite) {
        state.acceptedInvite?.let { code ->
            GuardianInviteLink.consume(context, code)
            showInvite = false
            inviteInput = ""
            Toast.makeText(context, "서로 친구가 되었어요.", Toast.LENGTH_LONG).show()
            model.consumeAcceptedInvite()
        }
    }

    val pending = state.rows.filter { it.status == "PENDING" }
    val friends = state.friends.orEmpty().filter { it.name.contains(query.trim(), ignoreCase = true) }
    Column(
        modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("친구", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
            IconButton(onClick = { showRequests = true; model.refreshFriends() }) {
                BadgedBox(badge = { if (pending.isNotEmpty()) Badge { Text(pending.size.toString()) } }) {
                    Icon(Icons.Default.NotificationsNone, "친구 요청 알림")
                }
            }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("이름 검색") }, singleLine = true)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            state.friends == null && state.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.friends != null && friends.isEmpty() ->
                Text(if (query.isBlank()) "등록된 친구가 없어요." else "검색 결과가 없어요.")
        }
        LazyColumn(Modifier.weight(1f)) {
            items(friends, key = { it.memberId }) { friend ->
                val registration = state.rows.firstOrNull {
                    it.userId == state.myId && it.guardianId == friend.memberId && it.status == "ACCEPTED"
                }
                ListItem(
                    headlineContent = { Text(friend.name) },
                    leadingContent = { Icon(Icons.Default.Shield, contentDescription = null, tint = SafeGreen) },
                    modifier = Modifier.clickable(enabled = registration != null && !state.busy) {
                        disconnectId = registration?.id
                    },
                )
                HorizontalDivider()
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onMonitor) {
                Icon(Icons.Default.Monitor, null)
                Spacer(Modifier.width(6.dp))
                Text("귀가 모니터링")
            }
            Button(onClick = { inviteInput = ""; showInvite = true }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("친구 추가")
            }
        }
    }

    if (showInvite) {
        val code = parseGuardianInvite(inviteInput)
        AlertDialog(
            onDismissRequest = { if (!state.busy) showInvite = false },
            title = { Text("친구 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("상대가 초대를 수락하면 서로 친구가 되어 각자의 귀가를 볼 수 있어요.")
                    OutlinedButton(enabled = !state.busy, onClick = model::issueInvite) {
                        Text("카카오톡으로 초대 보내기")
                    }
                    OutlinedTextField(
                        inviteInput,
                        { inviteInput = it },
                        label = { Text("받은 초대 링크 또는 코드") },
                        singleLine = true,
                        enabled = !state.busy,
                        isError = inviteInput.isNotBlank() && code == null,
                        supportingText = { if (inviteInput.isNotBlank() && code == null) Text("초대 링크 또는 코드를 확인해 주세요.") },
                    )
                    if (code != null) Text("수락하면 서로 친구가 되어 각자의 귀가를 볼 수 있어요. 서로의 위치, 귀가 상태와 개인정보 조회 권한이 허용됩니다.")
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = code != null && !state.busy, onClick = { code?.let(model::acceptInvite) }) {
                    Text("초대 수락")
                }
            },
            dismissButton = { TextButton(enabled = !state.busy, onClick = { showInvite = false }) { Text("닫기") } },
        )
    }

    if (showRequests) {
        AlertDialog(
            onDismissRequest = { showRequests = false },
            title = { Text("친구 요청 알림") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (pending.isEmpty()) item { Text("대기 중인 요청이 없어요.") }
                    items(pending, key = { it.id }) { row ->
                        PendingFriendRequest(row, row.guardianId == state.myId, state.busy, model::respond)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRequests = false }) { Text("닫기") } },
        )
    }

    disconnectId?.let { id ->
        val row = state.rows.firstOrNull { it.id == id && it.status == "ACCEPTED" }
        if (row != null) AlertDialog(
            onDismissRequest = { disconnectId = null },
            title = { Text("친구 연결을 해제할까요?") },
            text = { Text("${row.guardianName}님과의 연결이 해제됩니다.") },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = { disconnectId = null; model.respond(id, "revoke") }) {
                    Text("연결 해제")
                }
            },
            dismissButton = { TextButton(onClick = { disconnectId = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun PendingFriendRequest(
    row: GuardianRegistration,
    incoming: Boolean,
    busy: Boolean,
    respond: (Long, String) -> Unit,
) {
    ListItem(
        headlineContent = { Text(if (incoming) row.userName else row.guardianName) },
        supportingContent = { Text(if (incoming) "받은 요청" else "보낸 요청") },
    )
    Row {
        if (incoming) {
            TextButton(enabled = !busy, onClick = { respond(row.id, "accept") }) { Text("수락") }
            TextButton(enabled = !busy, onClick = { respond(row.id, "reject") }) { Text("거절") }
        } else {
            TextButton(enabled = !busy, onClick = { respond(row.id, "revoke") }) { Text("요청 취소") }
        }
    }
}
