package com.example.safepath_test1.ui.guardian

import android.content.Context
import android.util.AtomicFile
import com.example.safepath_test1.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class GuardianRouteArchive(context: Context, uid: String, sessionId: String) {
    private val safeSessionDir = runCatching { UUID.fromString(sessionId).toString() }
        .getOrElse { android.net.Uri.encode(sessionId.take(120)) }
    private val directory = File(
        File(File(context.filesDir, "guardian-routes"), android.net.Uri.encode(uid)),
        safeSessionDir,
    )

    suspend fun read(planned: Boolean): List<GeoPoint> = withContext(Dispatchers.IO) {
        val file = storage(planned)
        if (!file.baseFile.exists()) return@withContext emptyList()
        runCatching {
            val points = JSONArray(file.readFully().decodeToString())
            List(points.length()) { index ->
                val point = points.getJSONArray(index)
                GeoPoint(point.getDouble(1), point.getDouble(0))
            }
        }.getOrDefault(emptyList())
    }

    suspend fun save(points: List<GeoPoint>, planned: Boolean) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val file = storage(planned)
        val stream = file.startWrite()
        try {
            val coordinates = JSONArray()
            points.forEach { coordinates.put(JSONArray().put(it.longitude).put(it.latitude)) }
            stream.write(coordinates.toString().encodeToByteArray())
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun storage(planned: Boolean) = AtomicFile(File(directory, if (planned) "planned.json" else "travelled.json"))
}

internal fun archivedRouteLine(points: List<GeoPoint>): String? {
    if (points.size < 2) return null
    val coordinates = JSONArray()
    points.forEach { coordinates.put(JSONArray().put(it.longitude).put(it.latitude)) }
    return JSONObject().put("type", "LineString").put("coordinates", coordinates).toString()
}

internal class SelectedGuardianSessions(context: Context, uid: String) {
    private val preferences = context.getSharedPreferences(
        "selected_guardian_sessions_${android.net.Uri.encode(uid)}", Context.MODE_PRIVATE,
    )

    fun sessionsFor(userId: Long): Set<String> =
        preferences.getStringSet(userId.toString(), null).orEmpty().toSet()

    fun record(userId: Long, sessionId: String) {
        val sessions = sessionsFor(userId)
        if (sessionId !in sessions) {
            preferences.edit().putStringSet(userId.toString(), sessions + sessionId).apply()
        }
    }
}
