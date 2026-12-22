package com.example.safepath_test1.api

import android.content.Context
import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.*
import retrofit2.HttpException

data class GuardianRegistration(
    @SerializedName("id") val id: Long,
    @SerializedName("userId") val userId: Long,
    @SerializedName("userName") val userName: String,
    @SerializedName("guardianId") val guardianId: Long,
    @SerializedName("guardianName") val guardianName: String,
    @SerializedName("status") val status: String,
    @SerializedName("canViewLocation") val canViewLocation: Boolean,
    @SerializedName("canViewStatus") val canViewStatus: Boolean,
    @SerializedName("canViewPersonalInfo") val canViewPersonalInfo: Boolean,
)
data class BackendFriend(
    @SerializedName("memberId") val memberId: Long,
    @SerializedName("name") val name: String,
)
data class GuardianInvitation(
    @SerializedName("code") val code: String,
    @SerializedName("expiresAt") val expiresAt: String,
)
data class GuardianInvitationAcceptance(@SerializedName("code") val code: String)
data class GuardianRequest(@SerializedName("guardianId") val guardianId: Long)
data class GuardianPermissions(
    @SerializedName("canViewLocation") val canViewLocation: Boolean,
    @SerializedName("canViewStatus") val canViewStatus: Boolean,
    @SerializedName("canViewPersonalInfo") val canViewPersonalInfo: Boolean,
)
data class SosResult(
    @SerializedName("successCount") val successCount: Int,
    @SerializedName("failureCount") val failureCount: Int,
)
data class FcmTokenBody(@SerializedName("fcmToken") val fcmToken: String)
data class BackendSession(
    @SerializedName("id") val id: String,
    @SerializedName("startedAt") val startedAt: String,
    @SerializedName("selectedRoute") val selectedRoute: SelectedRouteBody? = null,
    @SerializedName("channelId") val channelId: String? = null,
)
data class MonitoringChannel(@SerializedName("channelId") val channelId: String)
data class RouteCoordinate(
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double,
)
internal data class RouteSearchBody(
    @SerializedName("origin") val origin: RouteCoordinate,
    @SerializedName("destination") val destination: RouteCoordinate,
)
internal data class ServerRoutes(
    @SerializedName("candidateCount") val candidateCount: Int,
    @SerializedName("routes") val routes: List<ServerRoute>,
)
internal data class ServerRoute(
    @SerializedName("type") val type: String,
    @SerializedName("coordinates") val coordinates: List<RouteCoordinate>,
    @SerializedName("distanceMeters") val distanceMeters: Double,
    @SerializedName("durationSeconds") val durationSeconds: Double,
    @SerializedName("safetyScore") val safetyScore: Double?,
    @SerializedName("observedFraction") val observedFraction: Double,
    @SerializedName("safetyFactors") val safetyFactors: Map<String, Int>,
    @SerializedName("sameAsTypes") val sameAsTypes: List<String>,
)

internal interface RouteSearchApi {
    @POST("api/routes")
    suspend fun routes(@Header("Authorization") auth: String, @Body body: RouteSearchBody): ServerRoutes
}
internal data class ServerFacility(
    @SerializedName("id") val id: Long,
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double,
    @SerializedName("facilityType") val facilityType: String,
)
internal data class ServerFacilityCluster(
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double,
    @SerializedName("count") val count: Long,
)
internal data class ServerFacilities(
    @SerializedName("mode") val mode: String,
    @SerializedName("facilities") val facilities: List<ServerFacility>?,
    @SerializedName("clusters") val clusters: List<ServerFacilityCluster>?,
)
internal interface FacilityApi {
    @GET("api/safety-facilities")
    suspend fun facilities(@Query("zoom") zoom: Int,
        @Query("southWestLat") south: Double, @Query("southWestLng") west: Double,
        @Query("northEastLat") north: Double, @Query("northEastLng") east: Double): ServerFacilities
}
internal class MapBackend(context: Context) {
    private val backend = AuthenticatedBackend(context, readTimeoutSeconds = 60)
    private val routes by lazy { backend.createApi(RouteSearchApi::class.java) }
    private val facilities by lazy {
        AuthenticatedBackend(context, readTimeoutSeconds = 12).createApi(FacilityApi::class.java)
    }
    suspend fun routes(origin: RouteCoordinate, destination: RouteCoordinate) =
        backend.request { routes.routes(it, RouteSearchBody(origin, destination)) }
    suspend fun facilities(zoom: Int, south: Double, west: Double, north: Double, east: Double) =
        facilities.facilities(zoom, south, west, north, east)
}
data class SelectedRouteBody(
    @SerializedName("type") val type: String,
    @SerializedName("coordinates") val coordinates: List<RouteCoordinate>,
    @SerializedName("distanceMeters") val distanceMeters: Double,
    @SerializedName("durationSeconds") val durationSeconds: Double,
    @SerializedName("safetyScore") val safetyScore: Double?,
    @SerializedName("destinationName") val destinationName: String?,
)
data class StartSessionBody(
    @SerializedName("guardianIds") val guardianIds: List<Long>,
    @SerializedName("selectedRoute") val selectedRoute: SelectedRouteBody?,
)
internal fun serverRouteType(value: String): String = when (value) {
    "Safe" -> "SAFEST"
    "Shortest" -> "FASTEST"
    "Recommended" -> "RECOMMENDED"
    else -> throw IllegalArgumentException("경로 유형을 확인해 주세요.")
}
data class RiskEventDetail(
    @SerializedName("id") val id: Long,
    @SerializedName("userId") val userId: Long,
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("eventType") val eventType: String,
    @SerializedName("description") val description: String,
    @SerializedName("status") val status: String,
    @SerializedName("detectedAt") val detectedAt: String,
)
data class GuardianPermissionResult(@SerializedName("allowed") val allowed: Boolean)
data class RiskEventRequest(
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("eventType") val eventType: String,
    @SerializedName("description") val description: String,
    @SerializedName("detectedAt") val detectedAt: String,
    @SerializedName("eventKey") val eventKey: String? = null,
)
data class RiskEventStatusRequest(@SerializedName("status") val status: String)
data class RiskEventResult(
    @SerializedName("id") val id: Long,
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("eventType") val eventType: String,
    @SerializedName("description") val description: String,
    @SerializedName("status") val status: String,
    @SerializedName("detectedAt") val detectedAt: String,
)
data class RiskMedia(
    @SerializedName("id") val id: Long,
    @SerializedName("eventId") val eventId: Long,
    @SerializedName("mediaType") val mediaType: String,
    @SerializedName("fileName") val fileName: String?,
    @SerializedName("uploadedAt") val uploadedAt: String,
)

data class VoiceProfileStatus(@SerializedName("registered") val registered: Boolean)
data class DeviationAnswerBody(
    @SerializedName("questionId") val questionId: String,
    @SerializedName("answer") val answer: String,
)

interface BackendApi {
    @GET("api/friends") suspend fun friends(@Header("Authorization") auth: String): List<BackendFriend>
    @POST("api/guardian-invitations") suspend fun issueGuardianInvitation(@Header("Authorization") auth: String): GuardianInvitation
    @POST("api/guardian-invitations/accept") suspend fun acceptGuardianInvitation(
        @Header("Authorization") auth: String, @Body body: GuardianInvitationAcceptance,
    ): GuardianRegistration

    @GET("api/voice-profiles/me") suspend fun voiceProfile(@Header("Authorization") auth: String): VoiceProfileStatus
    @DELETE("api/voice-profiles/me") suspend fun deleteVoiceProfile(@Header("Authorization") auth: String)

    @POST("api/safe-return/sessions/{id}/route-deviation-responses")
    suspend fun answerDeviation(@Header("Authorization") auth: String, @Path("id") session: String, @Body answer: DeviationAnswerBody)

    @GET("api/guardian-registrations") suspend fun guardians(@Header("Authorization") auth: String): List<GuardianRegistration>
    @POST("api/guardian-registrations") suspend fun requestGuardian(@Header("Authorization") auth: String, @Body body: GuardianRequest): GuardianRegistration
    @PATCH("api/guardian-registrations/{id}/{action}") suspend fun respond(@Header("Authorization") auth: String, @Path("id") id: Long, @Path("action") action: String): GuardianRegistration
    @PATCH("api/guardian-registrations/{id}/permissions") suspend fun permissions(@Header("Authorization") auth: String, @Path("id") id: Long, @Body body: GuardianPermissions): GuardianRegistration
    @GET("api/guardian-registrations/{id}/permissions/check") suspend fun checkPermission(@Header("Authorization") auth: String, @Path("id") id: Long, @Query("permissionType") permissionType: String): GuardianPermissionResult
    @PUT("api/notifications/fcm-token") suspend fun registerToken(@Header("Authorization") auth: String, @Body body: FcmTokenBody)
    @POST("api/notifications/sos") suspend fun sos(@Header("Authorization") auth: String): SosResult
    @POST("api/safe-return/sessions") suspend fun startSession(@Header("Authorization") auth: String, @Body body: StartSessionBody): BackendSession
    @GET("api/safe-return/sessions/{id}/status") suspend fun sessionStatus(@Header("Authorization") auth: String, @Path("id") id: String): BackendSession
    @PATCH("api/safe-return/sessions/{id}/end") suspend fun endSession(@Header("Authorization") auth: String, @Path("id") id: String)
    @GET("api/guardian/monitoring/sessions/users/{userId}/active") suspend fun activeSession(@Header("Authorization") auth: String, @Path("userId") userId: Long): retrofit2.Response<BackendSession>
    @GET("api/guardian/monitoring/sessions/{id}/channel") suspend fun monitoringChannel(@Header("Authorization") auth: String, @Path("id") id: String): MonitoringChannel
    @GET("api/guardian/monitoring/sessions/{id}/route") suspend fun monitoringRoute(@Header("Authorization") auth: String, @Path("id") id: String): retrofit2.Response<SelectedRouteBody>
    @GET("api/risk-events") suspend fun riskEvents(@Header("Authorization") auth: String, @Query("userId") userId: Long? = null, @Query("sessionId") sessionId: String? = null): List<RiskEventDetail>
    @GET("api/risk-events/{id}") suspend fun riskEvent(@Header("Authorization") auth: String, @Path("id") id: Long): RiskEventDetail
    @POST("api/risk-events") suspend fun createRiskEvent(@Header("Authorization") auth: String, @Body body: RiskEventRequest): RiskEventResult
    @PATCH("api/risk-events/{id}/status") suspend fun updateRiskEventStatus(@Header("Authorization") auth: String, @Path("id") id: Long, @Body body: RiskEventStatusRequest): RiskEventResult
    @GET("api/risk-events/{id}/medias") suspend fun riskMedia(@Header("Authorization") auth: String, @Path("id") id: Long): List<RiskMedia>
    @Multipart @POST("api/risk-events/{id}/medias") suspend fun uploadRiskMedia(@Header("Authorization") auth: String, @Path("id") id: Long, @Part file: MultipartBody.Part, @Part("mediaType") mediaType: RequestBody): RiskMedia
    @Streaming @GET("api/risk-events/{id}/medias") suspend fun downloadRiskMedia(@Header("Authorization") auth: String, @Path("id") id: Long, @Query("mediaId") mediaId: Long): ResponseBody
    @DELETE("api/risk-events/{id}/medias/{mediaId}") suspend fun deleteRiskMedia(@Header("Authorization") auth: String, @Path("id") id: Long, @Path("mediaId") mediaId: Long)
}

class BackendRepository(context: Context) {
    private val backend = AuthenticatedBackend(context, readTimeoutSeconds = 15, writeTimeoutSeconds = 60)
    private val api: BackendApi by lazy { backend.createApi(BackendApi::class.java) }
    suspend fun answerDeviation(session: String, question: String, answer: String) = backend.request { api.answerDeviation(it, session, DeviationAnswerBody(question, answer)) }
    suspend fun voiceProfile() = backend.request { api.voiceProfile(it) }
    suspend fun deleteVoiceProfile() = backend.request { api.deleteVoiceProfile(it) }
    suspend fun friends() = backend.request { api.friends(it) }
    suspend fun issueGuardianInvitation() = backend.request { api.issueGuardianInvitation(it) }
    suspend fun acceptGuardianInvitation(code: String) = backend.request {
        api.acceptGuardianInvitation(it, GuardianInvitationAcceptance(code))
    }
    suspend fun guardians() = backend.request { api.guardians(it) }
    suspend fun requestGuardian(id: Long) = backend.request { api.requestGuardian(it, GuardianRequest(id)) }
    suspend fun respond(id: Long, action: String) = backend.request { api.respond(it, id, action) }
    suspend fun suspendGuardian(id: Long) = backend.request { api.respond(it, id, "suspend") }
    suspend fun permissions(id: Long, value: GuardianPermissions) = backend.request { api.permissions(it, id, value) }
    suspend fun checkPermission(id: Long, type: String) = backend.request { api.checkPermission(it, id, type) }
    suspend fun registerToken(token: String) = backend.request { api.registerToken(it, FcmTokenBody(token)) }
    suspend fun sos() = backend.request { api.sos(it) }
    suspend fun startSession(guardianIds: List<Long>, route: SelectedRouteBody?) = backend.request { api.startSession(it, StartSessionBody(guardianIds, route)) }
    suspend fun sessionStatus(id: String) = backend.request { api.sessionStatus(it, id) }
    suspend fun endSession(id: String) = backend.request { api.endSession(it, id) }
    suspend fun activeSession(userId: Long): BackendSession? = backend.request {
        val response = api.activeSession(it, userId)
        if (!response.isSuccessful) throw HttpException(response)
        response.body()
    }
    suspend fun monitoringChannel(id: String) = backend.request { api.monitoringChannel(it, id) }
    suspend fun monitoringRoute(id: String): SelectedRouteBody? = backend.request {
        val response = api.monitoringRoute(it, id)
        if (!response.isSuccessful) throw HttpException(response)
        response.body()
    }
    suspend fun riskEvents(userId: Long? = null, sessionId: String? = null) =
        backend.request { api.riskEvents(it, userId, sessionId) }
    suspend fun riskEvent(id: Long) = backend.request { api.riskEvent(it, id) }
    suspend fun createRiskEvent(value: RiskEventRequest) = backend.request { api.createRiskEvent(it, value) }
    suspend fun updateRiskEventStatus(id: Long, status: String) = backend.request { api.updateRiskEventStatus(it, id, RiskEventStatusRequest(status)) }
    suspend fun riskMedia(id: Long) = backend.request { api.riskMedia(it, id) }
    suspend fun uploadRiskMedia(id: Long, file: MultipartBody.Part, mediaType: RequestBody) = backend.request { api.uploadRiskMedia(it, id, file, mediaType) }
    suspend fun downloadRiskMedia(id: Long, mediaId: Long) = backend.request { api.downloadRiskMedia(it, id, mediaId) }
    suspend fun deleteRiskMedia(id: Long, mediaId: Long) = backend.request { api.deleteRiskMedia(it, id, mediaId) }
}
