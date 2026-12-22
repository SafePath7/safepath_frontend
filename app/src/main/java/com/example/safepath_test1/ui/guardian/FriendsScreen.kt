package com.example.safepath_test1.ui.guardian

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.safepath_test1.api.BackendFriend
import com.example.safepath_test1.api.GuardianRegistration
import com.example.safepath_test1.friends.GuardianInviteLink
import com.example.safepath_test1.friends.parseGuardianInvite
import com.example.safepath_test1.friends.shareFriendInvite
import com.example.safepath_test1.ui.theme.AppBackground
import com.example.safepath_test1.ui.theme.AppBorder
import com.example.safepath_test1.ui.theme.DangerRed
import com.example.safepath_test1.ui.theme.SafeBlue
import com.example.safepath_test1.ui.theme.SafeGreen
import com.example.safepath_test1.ui.theme.SkyBlue
import com.example.safepath_test1.ui.theme.TextMain
import com.example.safepath_test1.ui.theme.TextMuted
import kotlinx.coroutines.delay

@Composable
internal fun FriendsScreen(modifier: Modifier, onMonitor: () -> Unit) {
    val context = LocalContext.current
    val model: BackendGuardianViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val invite by GuardianInviteLink.code.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var showInvite by rememberSaveable { mutableStateOf(false) }
    var manualInviteInput by rememberSaveable { mutableStateOf("") }
    var manualInviteError by remember { mutableStateOf<String?>(null) }
    var showRequests by rememberSaveable { mutableStateOf(false) }
    var selectedFriendId by rememberSaveable { mutableStateOf<Long?>(null) }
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
            Toast.makeText(context, "서로 친구가 되었어요.", Toast.LENGTH_LONG).show()
            model.consumeAcceptedInvite()
        }
    }

    val pending = state.rows.filter { it.status == "PENDING" }
    val accepted = state.rows.filter { it.status == "ACCEPTED" }
    val peopleIProtect = accepted.filter { it.guardianId == state.myId }
    val allFriends = (state.friends.orEmpty() + peopleIProtect.map { BackendFriend(it.userId, it.userName) })
        .distinctBy(BackendFriend::memberId)
    val friends = allFriends.filter { it.name.contains(query.trim(), ignoreCase = true) }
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
            state.friends == null && friends.isEmpty() && (state.busy || state.refreshing) -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.friends != null && friends.isEmpty() ->
                Text(if (query.isBlank()) "등록된 친구가 없어요." else "검색 결과가 없어요.")
        }
        LazyColumn(Modifier.weight(1f)) {
            items(friends, key = { it.memberId }) { friend ->
                val registration = accepted.firstOrNull {
                    it.userId == state.myId && it.guardianId == friend.memberId
                }
                val iAmGuardian = peopleIProtect.any { it.userId == friend.memberId }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { selectedFriendId = friend.memberId }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SkyBlue.copy(alpha = .12f),
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = null,
                                tint = SafeBlue,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    Text(
                        friend.name,
                        modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp),
                        color = TextMain,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = if (registration == null && iAmGuardian) "내가 보호하는 친구" else "등록된 보호자",
                            tint = SafeGreen,
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FloatingActionButton(
                onClick = onMonitor,
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                containerColor = Color.White,
                contentColor = SafeBlue,
            ) {
                Icon(Icons.Default.Monitor, contentDescription = "귀가 모니터링")
            }
            FloatingActionButton(
                onClick = { showInvite = true },
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                containerColor = SafeBlue,
                contentColor = Color.White,
            ) {
                Icon(Icons.Default.Add, contentDescription = "친구 추가")
            }
        }
    }

    if (showInvite) {
        AlertDialog(
            onDismissRequest = { if (!state.busy) showInvite = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Person, null, tint = SafeBlue, modifier = Modifier.size(28.dp))
                    }
                }
            },
            title = { Text("친구 추가", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "카카오톡으로 초대를 보내면 상대가 수락한 뒤 내 보호자로 등록돼요.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = model::issueInvite,
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Default.ChatBubbleOutline, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("카카오톡으로 초대 보내기")
                        }
                    }
                    HorizontalDivider(color = AppBorder)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "초대 링크나 코드를 받으셨다면 여기에 붙여 넣어 수락할 수 있어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                        OutlinedTextField(
                            value = manualInviteInput,
                            onValueChange = { manualInviteInput = it; manualInviteError = null },
                            label = { Text("초대 링크 또는 코드") },
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        manualInviteError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                val parsed = parseGuardianInvite(manualInviteInput)
                                if (parsed == null) {
                                    manualInviteError = "올바른 SafePath 초대 링크나 코드를 입력해 주세요."
                                } else {
                                    manualInviteError = null
                                    manualInviteInput = ""
                                    model.acceptInvite(parsed)
                                }
                            },
                            enabled = !state.busy && manualInviteInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Default.Link, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("초대 링크 수락하기")
                        }
                    }
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(enabled = !state.busy, onClick = { showInvite = false }) { Text("닫기") } },
        )
    }

    invite?.let { code ->
        AlertDialog(
            onDismissRequest = { if (!state.busy) GuardianInviteLink.consume(context, code) },
            title = { Text("친구 초대") },
            text = { Text("수락하면 초대한 사람의 위치, 귀가 상태와 개인정보를 볼 수 있는 보호자로 등록돼요.") },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = { model.acceptInvite(code) }) { Text("초대 수락") }
            },
            dismissButton = {
                TextButton(enabled = !state.busy, onClick = { GuardianInviteLink.consume(context, code) }) { Text("닫기") }
            },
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

    allFriends.firstOrNull { it.memberId == selectedFriendId }?.let { friend ->
        val guardianLink = accepted.firstOrNull { it.userId == state.myId && it.guardianId == friend.memberId }
        val protectedLink = peopleIProtect.firstOrNull { it.userId == friend.memberId }
        val protectsFriend = protectedLink != null
        val disconnectTarget = guardianLink ?: protectedLink
        val relationship = when {
            guardianLink != null && protectsFriend -> "서로의 보호자"
            protectsFriend -> "내가 보호하는 친구"
            else -> "내 보호자"
        }
        AlertDialog(
            onDismissRequest = { selectedFriendId = null },
            title = { Text("친구 정보", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(shape = CircleShape, color = SkyBlue.copy(alpha = .16f), modifier = Modifier.size(72.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Person, null, tint = SafeBlue, modifier = Modifier.size(40.dp))
                        }
                    }
                    Text(friend.name, color = TextMain, style = MaterialTheme.typography.titleLarge)
                    Surface(shape = RoundedCornerShape(18.dp), color = AppBackground, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("관계", color = TextMuted)
                                Text(relationship, color = TextMain, fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(color = AppBorder)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("전화번호", color = TextMuted)
                                Text("정보 없음", color = TextMain, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { selectedFriendId = null }, shape = RoundedCornerShape(14.dp)) { Text("확인") }
            },
            dismissButton = {
                if (disconnectTarget != null) {
                    TextButton(
                        enabled = !state.busy,
                        onClick = {
                            selectedFriendId = null
                            disconnectId = disconnectTarget.id
                        },
                    ) { Text("연결 해제", color = DangerRed) }
                }
            },
        )
    }

    disconnectId?.let { id ->
        val row = state.rows.firstOrNull { it.id == id && it.status == "ACCEPTED" }
        if (row != null) AlertDialog(
            onDismissRequest = { disconnectId = null },
            title = { Text("친구 연결을 해제할까요?") },
            text = {
                val otherName = if (row.userId == state.myId) row.guardianName else row.userName
                Text("${otherName}님과의 연결이 해제됩니다.")
            },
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
