package com.example.safepath_test1.ui.guardian

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.safepath_test1.api.AccountRepository
import com.example.safepath_test1.api.BackendFriend
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.GuardianPermissions
import com.example.safepath_test1.api.GuardianRegistration
import com.example.safepath_test1.api.RiskEventDetail
import com.example.safepath_test1.api.RiskMedia
import com.example.safepath_test1.api.RiskEventRequest
import com.example.safepath_test1.api.accountErrorMessage
import com.example.safepath_test1.api.clearResolvedGuardianNotifications
import com.example.safepath_test1.friends.cacheServerGuardians
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import retrofit2.HttpException

data class BackendGuardianState(
    val rows: List<GuardianRegistration> = emptyList(),
    val myId: Long? = null,
    val friends: List<BackendFriend>? = null,
    val inviteCode: String? = null,
    val acceptedInvite: String? = null,
    val busy: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val events: List<RiskEventDetail>? = null,
    val eventDetail: RiskEventDetail? = null,
    val eventMedia: List<RiskMedia> = emptyList(),
    val guardianInput: String = "",
    val sessionId: String? = null,
    val notice: String? = null,
    val isAdmin: Boolean = false,
)

class BackendGuardianViewModel(application: Application) : AndroidViewModel(application) {
    private val auth = FirebaseAuth.getInstance()
    private val accounts = AccountRepository(application)
    private val backend = BackendRepository(application)
    private val mutableState = MutableStateFlow(BackendGuardianState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var refreshJob: Job? = null
    private var accountUid: String? = null
    private var pendingFriendsRefresh = false
    private val sessions = application.getSharedPreferences("backend_sessions", Application.MODE_PRIVATE)
    private val listener = FirebaseAuth.AuthStateListener { firebase ->
        val uid = firebase.currentUser?.uid
        if (uid != accountUid) {
            job?.cancel()
            refreshJob?.cancel()
            accountUid = uid
            mutableState.value = BackendGuardianState()
            if (uid != null) {
                if (pendingFriendsRefresh) refreshFriends() else refresh()
            }
        }
    }

    init { auth.addAuthStateListener(listener) }

    private suspend fun load(uid: String) {
        val account = accounts.profile()
        val registrations = backend.guardians()
        val isAdmin = try { auth.currentUser?.getIdToken(false)?.await()?.claims?.get("admin") == true }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { false }
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(myId = account.userId, rows = registrations) }
        clearResolvedGuardianNotifications(getApplication(), uid, account.userId, registrations)
        cacheServerGuardians(getApplication(), uid, registrations.filter {
            it.userId == account.userId && it.status == "ACCEPTED" && it.canViewLocation
        }.map { GuardianItem(it.id.toString(), it.guardianName, "보호자", "") })
        var sessionId = sessions.getString(uid, null)
        if (sessionId != null) {
            try { backend.sessionStatus(sessionId) }
            catch (error: HttpException) {
                if (error.code() != 404) throw error
                val app = getApplication<Application>()
                val channel = sessions.getString("$uid.channel", null)
                sessions.edit()
                    .remove(uid)
                    .remove("$uid.channel")
                    .remove("$uid.phone_voice")
                    .remove("$uid.guardians_session")
                    .remove("$uid.guardian_names")
                    .apply()
                com.example.safepath_test1.session.JourneyEndAuth.forget(app, uid, sessionId)
                com.example.safepath_test1.session.JourneyEndAuth.clear()
                app.stopService(android.content.Intent(app, com.example.safepath_test1.session.JourneyLocationService::class.java))
                if (channel != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { com.example.safepath_test1.session.LocationQueue(app).use { it.clear(uid, channel) } }
                    }
                }
                sessionId = null
            }
        }
        mutableState.update {
            it.copy(myId = account.userId, rows = registrations, sessionId = sessionId, isAdmin = isAdmin)
        }
    }

    private fun perform(invitationErrors: Boolean = false, action: suspend (String) -> Unit) {
        val uid = accountUid ?: return
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, error = null, notice = null) }
        job = viewModelScope.launch {
            try {
                action(uid)
                check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (accountUid == uid) mutableState.update {
                    it.copy(error = if (invitationErrors) invitationErrorMessage(error) else accountErrorMessage(error))
                }
            } finally {
                if (accountUid == uid) {
                    mutableState.update { it.copy(busy = false) }
                    if (pendingFriendsRefresh) refreshFriends()
                }
            }
        }
    }

    fun refresh() = perform { load(it) }
    fun refreshFriends() {
        val uid = accountUid
        if (uid == null || mutableState.value.busy) {
            pendingFriendsRefresh = true
            return
        }
        if (refreshJob?.isActive == true) return
        pendingFriendsRefresh = false
        mutableState.update { it.copy(refreshing = true) }
        refreshJob = viewModelScope.launch {
            try {
                load(uid)
                loadFriends(uid)
                if (accountUid == uid) mutableState.update { it.copy(error = null) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (accountUid == uid) mutableState.update { it.copy(error = accountErrorMessage(error)) }
            } finally {
                if (accountUid == uid) mutableState.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun loadFriends(uid: String) {
        val friends = try {
            backend.friends()
        } catch (error: HttpException) {
            if (error.code() != 503) throw error
            val state = mutableState.value
            state.rows
                .filter { it.userId == state.myId && it.status == "ACCEPTED" }
                .map { BackendFriend(it.guardianId, it.guardianName) }
        }
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(friends = friends.distinctBy(BackendFriend::memberId)) }
    }

    fun issueInvite() = perform { uid ->
        val invitation = backend.issueGuardianInvitation()
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(inviteCode = invitation.code) }
    }

    fun acceptInvite(code: String) = perform(invitationErrors = true) { uid ->
        val registration = backend.acceptGuardianInvitation(code)
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        check(registration.status == "ACCEPTED") { "초대를 수락하지 못했습니다." }
        mutableState.update { it.copy(acceptedInvite = code) }
        load(uid)
        loadFriends(uid)
    }

    fun consumeInvite() = mutableState.update { it.copy(inviteCode = null) }
    fun consumeAcceptedInvite() = mutableState.update { it.copy(acceptedInvite = null) }

    fun consumeNotice() = mutableState.update { it.copy(notice = null) }
    fun changeGuardianInput(value: String) { mutableState.update { it.copy(guardianInput = value.filter(Char::isDigit)) } }
    fun requestGuardian(id: Long) = perform { uid ->
        val myId = accounts.profile().userId
        val registrations = backend.guardians()
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(myId = myId, rows = registrations) }
        val existing = registrations.filter { it.userId == myId && it.guardianId == id }
        val message = when {
            existing.any { it.status == "ACCEPTED" } -> "이미 등록된 보호자입니다."
            existing.any { it.status == "PENDING" } -> "이미 보호자 신청을 보냈습니다."
            else -> null
        }
        if (message != null) {
            mutableState.update { it.copy(notice = message) }
            return@perform
        }
        backend.requestGuardian(id)
        load(uid)
        mutableState.update { it.copy(guardianInput = "") }
    }
    fun respond(id: Long, action: String) = perform { uid ->
        val updated = backend.respond(id, action)
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        val current = mutableState.updateAndGet { state ->
            val friends = if (updated.userId == state.myId && updated.status != "ACCEPTED") {
                state.friends?.filterNot { it.memberId == updated.guardianId }
            } else state.friends
            state.copy(rows = state.rows.map { if (it.id == id) updated else it }, friends = friends)
        }
        current.myId?.let { clearResolvedGuardianNotifications(getApplication(), uid, it, current.rows) }
        load(uid)
        if (current.friends != null) loadFriends(uid)
    }
    fun updatePermissions(id: Long, value: GuardianPermissions) = perform { uid -> backend.permissions(id, value); load(uid) }
    fun suspendGuardian(id: Long) = perform { uid -> backend.suspendGuardian(id); load(uid) }
    fun loadEvents() = perform { uid ->
        val events = backend.riskEvents()
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(events = events) }
    }
    fun dismissEvents() { mutableState.update { it.copy(events = null) } }
    fun loadEventDetail(id: Long) = perform { uid ->
        val event = backend.riskEvent(id)
        val media = backend.riskMedia(id)
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(eventDetail = event, eventMedia = media) }
    }
    fun dismissEventDetail() { mutableState.update { it.copy(eventDetail = null, eventMedia = emptyList()) } }
    fun createEvent(description: String) = perform { uid ->
        val sessionId = mutableState.value.sessionId ?: error("진행 중인 서버 세션이 없습니다.")
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        backend.createRiskEvent(RiskEventRequest(sessionId, "MANUAL", description.trim(), timestamp))
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(notice = "위험 기록을 저장했습니다.") }
    }
    fun resolveEvent(id: Long) = perform { uid ->
        val result = backend.updateRiskEventStatus(id, "RESOLVED")
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { current ->
            current.copy(
                eventDetail = current.eventDetail?.let { if (it.id == id) it.copy(status = result.status) else it },
                events = current.events?.map { if (it.id == id) it.copy(status = result.status) else it },
                notice = "위험 기록을 해결 완료로 변경했습니다.",
            )
        }
    }
    fun downloadMedia(eventId: Long, mediaId: Long, destination: Uri) = perform { uid ->
        val body = backend.downloadRiskMedia(eventId, mediaId)
        body.use { response ->
            withContext(Dispatchers.IO) {
                check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
                val output = getApplication<Application>().contentResolver.openOutputStream(destination)
                    ?: error("저장할 파일을 열 수 없습니다.")
                output.use { response.byteStream().copyTo(it) }
            }
        }
        mutableState.update { it.copy(notice = "첨부파일을 저장했습니다.") }
    }
    fun uploadMedia(eventId: Long, source: Uri) = perform { uid ->
        val context = getApplication<Application>()
        val bytes = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(source) ?: error("첨부파일을 열 수 없습니다.")
            input.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    check(output.size() + count <= 10 * 1024 * 1024) { "첨부파일은 10MB 이하여야 합니다." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        }
        check(bytes.isNotEmpty()) { "빈 파일은 첨부할 수 없습니다." }
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        val mime = context.contentResolver.getType(source) ?: "application/octet-stream"
        val type = when { mime.startsWith("image/") -> "IMAGE"; mime.startsWith("audio/") -> "AUDIO"; else -> "FILE" }
        val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        val name = if (extension.isNullOrBlank()) "attachment" else "attachment.$extension"
        val part = MultipartBody.Part.createFormData("file", name, RequestBody.create(MediaType.parse(mime), bytes))
        val uploaded = backend.uploadRiskMedia(eventId, part, RequestBody.create(MediaType.parse("text/plain"), type))
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(eventMedia = it.eventMedia + uploaded, notice = "첨부파일을 업로드했습니다.") }
    }
    fun deleteMedia(eventId: Long, mediaId: Long) = perform { uid ->
        backend.deleteRiskMedia(eventId, mediaId)
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        mutableState.update { it.copy(eventMedia = it.eventMedia.filterNot { media -> media.id == mediaId }, notice = "첨부파일을 삭제했습니다.") }
    }
    override fun onCleared() {
        auth.removeAuthStateListener(listener)
        job?.cancel()
        refreshJob?.cancel()
        super.onCleared()
    }
}

private fun invitationErrorMessage(error: Exception): String {
    val response = (error as? HttpException)?.response()
    if (response?.code() in listOf(400, 404, 409)) {
        val detail = response?.errorBody()?.let { body ->
            runCatching {
                val source = body.source()
                source.request(4097)
                @Suppress("DEPRECATION")
                val buffer = source.buffer()
                require(buffer.size() <= 4096)
                org.json.JSONObject(buffer.clone().readUtf8()).optString("detail")
            }.getOrNull()
        }
        if (!detail.isNullOrBlank()) return detail
    }
    return accountErrorMessage(error)
}
