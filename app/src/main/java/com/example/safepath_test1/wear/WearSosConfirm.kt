package com.example.safepath_test1.wear

import android.content.Context
import com.example.safepath_test1.wear.comm.SosConfirmStates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 앱이 늦게 열렸을 때 이보다 오래된 워치 SOS 요청은 처리하지 않는다(ms). */
private const val WATCH_REQUEST_MAX_AGE_MS = 60_000L

/**
 * 폰과 워치의 SOS 확인 창을 하나처럼 맞춘다. 서버 발송은 폰의 sendSos() 하나에서만 한다.
 *
 * - 워치의 요청(열기·전송·취소)은 WearSosRelayService가 [onWatchRequest]로 넣는다. SafePathMain이 [request]를 받아
 *   기존 확인 창과 sendSos()로 처리하고 [consume]한다.
 * - SafePathMain은 확인 창·발송 상태가 바뀔 때마다 [syncPhone]을 불러, 워치가 같은 화면을 보여 주게 한다.
 * - 폰 SOS 버튼이 막혔는지(sosBlocked)도 함께 보내서 워치 SOS 버튼을 같이 막는다. 바뀌기만 했으면 SYNC로 보낸다.
 * - 확인 창 ID는 창을 연 기기의 시각이다. 워치가 연 창이면 [adopt]로 그 ID를 이어 받아 워치가 새 창으로 보지 않게 한다.
 *
 * [syncPhone]·[adopt]·[isCurrent]는 SafePathMain(메인 스레드)에서만 부른다.
 */
internal object WearSosConfirm {
    /** 워치가 보낸 SOS 요청. [action]은 SosRequestActions의 값이고, [receivedAt]은 폰이 받은 시각(ms)이다. */
    internal data class Request(val action: String, val requestId: Long, val receivedAt: Long)

    private val requestFlow = MutableStateFlow<Request?>(null)

    /** 아직 처리하지 않은 워치 요청. 없으면 null이다. */
    val request: StateFlow<Request?> = requestFlow.asStateFlow()

    private var requestId = 0L
    private var shown = false
    private var pending = false
    private var sent = false
    private var blocked = false
    private var synced = false

    /** 워치의 SOS 요청을 받았다. 앱 화면이 없으면 화면이 열릴 때 처리된다. */
    fun onWatchRequest(action: String, requestId: Long) {
        if (requestId <= 0L) return
        requestFlow.value = Request(action, requestId, System.currentTimeMillis())
    }

    /** 처리할 요청을 지운다. 오래된 요청이면 false를 돌려준다(처리하지 말고 버린다). */
    fun consume(request: Request): Boolean {
        requestFlow.compareAndSet(request, null)
        return System.currentTimeMillis() - request.receivedAt <= WATCH_REQUEST_MAX_AGE_MS
    }

    /** 워치가 연 확인 창 [requestId]를 이어 받는다. 이미 다른 창이 열려 있거나 보내는 중이면 그대로 둔다. */
    fun adopt(requestId: Long) {
        if (!shown && !pending) this.requestId = requestId
    }

    /** [requestId]가 지금 열린 확인 창인지. */
    fun isCurrent(requestId: Long): Boolean = requestId == this.requestId

    /** 이미 위험이 확정돼 SOS를 다시 보낼 수 없을 때 워치 요청에 답한다. 보호자에게는 이미 알렸다. */
    fun reportAlreadySent(context: Context, requestId: Long) {
        WearMessenger.sendSosConfirm(context, requestId, SosConfirmStates.SENT, blocked = true)
    }

    /**
     * 폰의 SOS 확인 창 상태를 워치에 맞춘다. [shown]: 확인 창이 떠 있음, [pending]: 서버로 보내는 중,
     * [sent]: 발송 완료 창이 떠 있음, [blocked]: SOS 버튼이 막힘. 바뀐 것만 보낸다.
     * 처음 부를 때는 워치가 옛 막힘 상태를 들고 있을 수 있어 막힘 여부를 한 번 보낸다.
     */
    fun syncPhone(
        context: Context,
        shown: Boolean,
        pending: Boolean,
        sent: Boolean,
        blocked: Boolean,
    ) {
        val wasShown = this.shown
        val wasPending = this.pending
        val wasSent = this.sent
        val blockedChanged = !synced || blocked != this.blocked
        this.shown = shown
        this.pending = pending
        this.sent = sent
        this.blocked = blocked
        synced = true
        fun send(state: String) = WearMessenger.sendSosConfirm(context, requestId, state, blocked)
        when {
            shown && !wasShown -> {
                if (requestId == 0L) requestId = System.currentTimeMillis()
                send(SosConfirmStates.OPEN)
            }
            wasPending && !pending -> {
                if (requestId != 0L) {
                    send(if (sent) SosConfirmStates.SENT else SosConfirmStates.FAILED)
                } else if (blockedChanged) {
                    send(SosConfirmStates.SYNC)
                }
                requestId = 0L
            }
            // 보내기 시작하면서 창이 닫힌 것은 취소가 아니다(pending이 함께 켜진다).
            wasShown && !shown && !pending -> {
                send(SosConfirmStates.CLOSED)
                requestId = 0L
            }
            blockedChanged -> send(SosConfirmStates.SYNC)
        }
        // 발송 완료 창을 닫으면 워치의 위험상황 화면도 길안내로 돌려보낸다.
        if (wasSent && !sent) WearMessenger.sendRelease(context)
    }
}
