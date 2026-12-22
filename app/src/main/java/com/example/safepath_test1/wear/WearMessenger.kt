package com.example.safepath_test1.wear

import android.content.Context
import android.util.Log
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.ReleaseKeys
import com.example.safepath_test1.wear.comm.RiskCheckKeys
import com.example.safepath_test1.wear.comm.RouteDeviationCheckKeys
import com.example.safepath_test1.wear.comm.SosAckKeys
import com.example.safepath_test1.wear.comm.SosConfirmKeys
import com.example.safepath_test1.wear.comm.StatusKeys
import com.example.safepath_test1.wear.comm.StatusStates
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * 워치로 보내는 회전 안내 한 단계. Mapbox Directions 응답(steps=true)의 각 step에서
 * maneuver.location을 [point]로, maneuver.type을 [type]으로, maneuver.modifier를 [modifier]로 그대로 옮긴다.
 */
internal data class WearRouteStep(val point: GeoPoint, val type: String, val modifier: String?)

/**
 * 동일한 applicationId를 사용하는 휴대폰과 워치 사이에 DataClient로 경로 상태를 전송한다.
 * MessageClient는 실기기에서 전송 오류가 발생해, 실기기에서 확인된 DataClient를 사용한다.
 * 동일한 데이터는 중복 전송되지 않으므로 매 호출마다 updatedAt을 포함한다.
 */
internal object WearMessenger {
    private const val TAG = "WearMessenger"

    /**
     * 경로 선을 워치로 보내기 전에 이 개수 이하의 점으로 줄인다. 작은 워치 화면에는 충분하고,
     * 실제 걷는 경로가 아무리 길어도 DataItem 크기를 작게 유지한다.
     */
    private const val MAX_ROUTE_POINTS = 150

    /** 직선 구간의 점은 지우되 모퉁이는 남기는 허용 오차(m). 워치가 모퉁이로 회전 안내를 계산한다. */
    private const val SIMPLIFY_TOLERANCE_M = 3.0

    private fun send(
        context: Context,
        state: String,
        routeType: String? = null,
        distanceMeters: Double? = null,
        destinationName: String? = null,
        routeLineGeoJson: String? = null,
        destinationPoint: GeoPoint? = null,
        currentPoint: GeoPoint? = null,
        routeSteps: List<WearRouteStep>? = null,
    ) {
        val putDataMapRequest =
            PutDataMapRequest.create(DataLayerPaths.STATUS).apply {
                dataMap.putString(StatusKeys.STATE, state)
                if (routeType != null) dataMap.putString(StatusKeys.ROUTE_TYPE, routeType)
                if (distanceMeters != null) {
                    dataMap.putDouble(StatusKeys.DISTANCE_METERS, distanceMeters)
                }
                if (destinationName != null) {
                    dataMap.putString(StatusKeys.DESTINATION_NAME, destinationName)
                }
                routeLineGeoJson?.let { geoJson ->
                    val points = simplifyForWatch(parseGeoJsonPoints(geoJson))
                    if (points.isNotEmpty()) {
                        dataMap.putString(StatusKeys.ROUTE_POINTS, encodePoints(points))
                    }
                }
                destinationPoint?.let {
                    dataMap.putDouble(StatusKeys.DEST_LAT, it.latitude)
                    dataMap.putDouble(StatusKeys.DEST_LNG, it.longitude)
                }
                currentPoint?.let {
                    dataMap.putDouble(StatusKeys.CUR_LAT, it.latitude)
                    dataMap.putDouble(StatusKeys.CUR_LNG, it.longitude)
                }
                routeSteps
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { dataMap.putString(StatusKeys.ROUTE_STEPS, encodeSteps(it)) }
                dataMap.putLong(StatusKeys.UPDATED_AT, System.currentTimeMillis())
            }
        val request = putDataMapRequest.asPutDataRequest().setUrgent()

        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener {
                Log.i(
                    TAG,
                    "DataClient synced state=$state routeType=$routeType " +
                        "destination=$destinationName",
                )
            }
            .addOnFailureListener { e -> Log.e(TAG, "DataClient sync failed for state=$state", e) }
    }

    /**
     * 워치의 위험상황 화면을 닫고 길안내로 돌아가게 하는 해제 신호를 보낸다.
     * 워치는 위험상황일 때 온 신호만 받아들이고, 두 기기 시계가 5초까지 어긋나는 것은 봐준다.
     * 같은 내용은 다시 전달되지 않으므로 매번 updatedAt(현재 시각)을 담는다.
     * 데이터 계층에 저장되면 [onResult]에 true, 실패하면 false를 돌려준다.
     */
    fun sendRelease(context: Context, onResult: (Boolean) -> Unit = {}) {
        val request =
            PutDataMapRequest.create(DataLayerPaths.RELEASE)
                .apply { dataMap.putLong(ReleaseKeys.UPDATED_AT, System.currentTimeMillis()) }
                .asPutDataRequest()
                .setUrgent()
        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener {
                Log.i(TAG, "Release signal synced")
                onResult(true)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Release signal failed", e)
                onResult(false)
            }
    }

    /**
     * 워치가 보낸 SOS를 받았다고 답장한다. 워치는 이 답장이 와야 위험상황 화면에 "전달됨"을 보여 준다.
     * [triggeredAt]은 워치가 SOS에 담아 보낸 값을 그대로 돌려준다. 워치는 지금 위험상황의 요청 시각과 같을 때만 받아들인다.
     */
    fun sendSosAck(context: Context, triggeredAt: Long) {
        val request =
            PutDataMapRequest.create(DataLayerPaths.SOS_ACK)
                .apply { dataMap.putLong(SosAckKeys.TRIGGERED_AT, triggeredAt) }
                .asPutDataRequest()
                .setUrgent()
        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener { Log.i(TAG, "SOS ack synced triggeredAt=$triggeredAt") }
            .addOnFailureListener { e -> Log.e(TAG, "SOS ack failed", e) }
    }

    /**
     * 폰 SOS 확인 창의 상태([state]: SosConfirmStates의 값)를 워치에 보낸다. 워치는 같은 확인 화면을 띄우거나 닫고,
     * 발송 결과를 보여 준다. [requestId]로 워치의 확인 화면과 같은 창인지 맞춘다(WearSosConfirm).
     * [blocked]는 폰 SOS 버튼이 막혀 있는지로, 워치도 SOS 버튼을 같이 막는다.
     * 같은 상태를 다시 보내도 걸러지지 않게 매번 updatedAt(현재 시각)을 담는다.
     */
    fun sendSosConfirm(context: Context, requestId: Long, state: String, blocked: Boolean) {
        val request =
            PutDataMapRequest.create(DataLayerPaths.SOS_CONFIRM)
                .apply {
                    dataMap.putLong(SosConfirmKeys.REQUEST_ID, requestId)
                    dataMap.putString(SosConfirmKeys.STATE, state)
                    dataMap.putBoolean(SosConfirmKeys.BLOCKED, blocked)
                    dataMap.putLong(SosConfirmKeys.UPDATED_AT, System.currentTimeMillis())
                }
                .asPutDataRequest()
                .setUrgent()
        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener {
                Log.i(TAG, "SOS confirm synced requestId=$requestId state=$state blocked=$blocked")
            }
            .addOnFailureListener { e -> Log.e(TAG, "SOS confirm failed state=$state", e) }
    }

    /**
     * 경로 이탈 확인 질문의 상태([state]: RouteDeviationStates의 값)를 워치에 보낸다(명세 W-03).
     * 워치는 열림이면 같은 질문을 띄우고, 닫힘이면 닫는다. [deadlineAt]은 응답 마감 시각(ms)으로,
     * 워치가 폰과 같은 남은 초를 보여 주는 기준이다. 같은 내용도 걸러지지 않게 매번 updatedAt을 담는다.
     */
    fun sendRouteDeviationCheck(
        context: Context,
        questionId: String,
        state: String,
        deadlineAt: Long,
    ) {
        val request =
            PutDataMapRequest.create(DataLayerPaths.ROUTE_DEVIATION_CHECK)
                .apply {
                    dataMap.putString(RouteDeviationCheckKeys.QUESTION_ID, questionId)
                    dataMap.putString(RouteDeviationCheckKeys.STATE, state)
                    dataMap.putLong(RouteDeviationCheckKeys.DEADLINE_AT, deadlineAt)
                    dataMap.putLong(RouteDeviationCheckKeys.UPDATED_AT, System.currentTimeMillis())
                }
                .asPutDataRequest()
                .setUrgent()
        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener {
                Log.i(TAG, "Route deviation check synced questionId=$questionId state=$state")
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Route deviation check failed state=$state", e)
            }
    }

    /**
     * 워치에 위험 확인 질문("괜찮으신가요?")을 보낸다. 워치는 확인 질문 화면을 띄우고, 답을 WearRiskRelayService로 보낸다.
     * 워치는 질문 시각이 30초(+시계 오차 5초)보다 오래됐거나 이미 답한 [eventId]면 띄우지 않는다.
     * 같은 이벤트를 다시 물어도 걸러지지 않게 매번 requestedAt(현재 시각)을 담는다.
     */
    fun sendRiskCheck(context: Context, eventId: String, riskType: String) {
        val requestedAt = System.currentTimeMillis()
        val request =
            PutDataMapRequest.create(DataLayerPaths.RISK_CHECK)
                .apply {
                    dataMap.putString(RiskCheckKeys.EVENT_ID, eventId)
                    dataMap.putString(RiskCheckKeys.RISK_TYPE, riskType)
                    dataMap.putLong(RiskCheckKeys.REQUESTED_AT, requestedAt)
                }
                .asPutDataRequest()
                .setUrgent()
        Wearable.getDataClient(context)
            .putDataItem(request)
            .addOnSuccessListener {
                Log.i(TAG, "Risk check synced eventId=$eventId riskType=$riskType at=$requestedAt")
            }
            .addOnFailureListener { e -> Log.e(TAG, "Risk check failed eventId=$eventId", e) }
    }

    /**
     * 세션이 끝나 워치를 대기 화면으로 보낸다. 워치가 위험상황이었으면(WatchAlertState) 그 기록과 남은 SOS 알림을
     * 지우고, 워치의 위험상황 화면도 해제 신호로 닫는다. 위험 해제 없이 세션을 끝내면 기록이 남아
     * 다음 세션 시작부터 SOS가 막혔다(sosBlocked).
     */
    fun sendIdle(context: Context) {
        if (WatchAlertState.requestedAt.value != null) {
            Log.i(TAG, "Session ended during watch alert - clearing it")
            WatchAlertState.clear()
            cancelSosNotification(context)
            sendRelease(context)
        }
        WearMapImageSender.reset()
        releaseVoiceDecoder()
        send(context, StatusStates.IDLE)
    }

    fun sendRouteSearching(context: Context) {
        send(context, StatusStates.SEARCHING)
    }

    /**
     * `routeLineGeoJson`과 `destinationPoint`는 경로 모양이라 선택한 경로가 바뀔 때만 다시 보내면 된다.
     * `currentPoint`는 걷는 사람의 실시간 GPS 위치라 갱신될 때마다(SafePathApp의 위치 리스너, 약 5초·5m마다)
     * 다시 보내서 워치 미니맵의 현재 위치 점이 따라 움직이게 한다. 경로를 한 번 찍어 보내는 것이 아니라
     * 실시간 위치가 핵심이다(보호자용 귀가 화면이 고정된 경로가 아니라 실시간 위치를 따라가는 것과 같은 이유).
     */
    fun sendRouteFound(
        context: Context,
        routeType: String,
        destinationName: String?,
        distanceMeters: Double,
        routeLineGeoJson: String? = null,
        destinationPoint: GeoPoint? = null,
        currentPoint: GeoPoint? = null,
        routeSteps: List<WearRouteStep>? = null,
    ) {
        // 워치 미니맵 배경 지도 이미지: 사용자 위치(없으면 경로 시작점) 기준으로, 이미지 중심에서 충분히
        // 멀어졌을 때만 새로 받아서 보낸다(WearMapImageSender가 걸러 주므로 매번 불러도 된다).
        val mapCenter =
            currentPoint ?: routeLineGeoJson?.let { parseGeoJsonPoints(it).firstOrNull() }
        mapCenter?.let { WearMapImageSender.sendIfNeeded(context, it) }
        send(
            context,
            StatusStates.FOUND,
            routeType = routeType,
            distanceMeters = distanceMeters,
            destinationName = destinationName,
            routeLineGeoJson = routeLineGeoJson,
            destinationPoint = destinationPoint,
            currentPoint = currentPoint,
            routeSteps = routeSteps,
        )
    }

    /**
     * 회전 안내를 "lat,lng,type,modifier;..." 한 줄로 만든다. 워치의 decodeRouteSteps가 같은 형식을 읽는다.
     * 구분 글자(쉼표, 세미콜론)가 값 안에 섞여 형식이 깨지지 않게 지운다.
     */
    private fun encodeSteps(steps: List<WearRouteStep>): String =
        steps.joinToString(";") { step ->
            fun clean(value: String?) = value.orEmpty().replace(",", " ").replace(";", " ").trim()
            String.format(
                Locale.US,
                "%.6f,%.6f,%s,%s",
                step.point.latitude,
                step.point.longitude,
                clean(step.type),
                clean(step.modifier),
            )
        }

    /** 모퉁이는 남기고 직선 위의 점만 줄인 뒤, 그래도 많으면 균등하게 줄인다. */
    private fun simplifyForWatch(points: List<GeoPoint>): List<GeoPoint> =
        downsample(douglasPeucker(points, SIMPLIFY_TOLERANCE_M), MAX_ROUTE_POINTS)

    /** Douglas-Peucker: 양 끝을 잇는 직선에서 [toleranceMeters] 넘게 벗어난 점만 남긴다. */
    private fun douglasPeucker(points: List<GeoPoint>, toleranceMeters: Double): List<GeoPoint> {
        if (points.size < 3) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, points.lastIndex))
        while (stack.isNotEmpty()) {
            val range = stack.removeLast()
            val start = range[0]
            val end = range[1]
            var farthest = 0.0
            var farthestIndex = -1
            for (i in start + 1 until end) {
                val distance = distanceToSegmentMeters(points[i], points[start], points[end])
                if (distance > farthest) {
                    farthest = distance
                    farthestIndex = i
                }
            }
            if (farthestIndex != -1 && farthest > toleranceMeters) {
                keep[farthestIndex] = true
                stack.addLast(intArrayOf(start, farthestIndex))
                stack.addLast(intArrayOf(farthestIndex, end))
            }
        }
        return points.filterIndexed { index, _ -> keep[index] }
    }

    /** 점 [p]에서 선분 a-b까지의 거리(m). 짧은 거리라 평면으로 근사한다. */
    private fun distanceToSegmentMeters(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val cosLat = cos(Math.toRadians(a.latitude))
        fun x(g: GeoPoint) = (g.longitude - a.longitude) * cosLat * 111_320.0
        fun y(g: GeoPoint) = (g.latitude - a.latitude) * 110_540.0
        val bx = x(b)
        val by = y(b)
        val px = x(p)
        val py = y(p)
        val lengthSquared = bx * bx + by * by
        if (lengthSquared == 0.0) return hypot(px, py)
        val t = ((px * bx + py * by) / lengthSquared).coerceIn(0.0, 1.0)
        return hypot(px - t * bx, py - t * by)
    }

    private fun downsample(points: List<GeoPoint>, maxPoints: Int): List<GeoPoint> {
        if (points.size <= maxPoints) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        return (0 until maxPoints).map { i ->
            points[(i * step).roundToInt().coerceIn(0, points.size - 1)]
        }
    }

    private fun encodePoints(points: List<GeoPoint>): String =
        points.joinToString(";") {
            String.format(Locale.US, "%.6f,%.6f", it.latitude, it.longitude)
        }

    internal fun parseGeoJsonPoints(geoJson: String): List<GeoPoint> =
        try {
            val coordinates = JSONObject(geoJson).optJSONArray("coordinates") ?: return emptyList()
            buildList {
                for (index in 0 until coordinates.length()) {
                    val coordinate = coordinates.optJSONArray(index) ?: continue
                    val longitude = coordinate.optDouble(0, Double.NaN)
                    val latitude = coordinate.optDouble(1, Double.NaN)
                    if (latitude.isFinite() && longitude.isFinite()) {
                        add(GeoPoint(latitude, longitude))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse route GeoJSON for watch map", e)
            emptyList()
        }
}
