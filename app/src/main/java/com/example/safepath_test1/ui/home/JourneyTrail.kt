package com.example.safepath_test1.ui.home

import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.wear.haversineMeters
import org.json.JSONArray
import org.json.JSONObject

/** Filters implausible GPS teleports based on elapsed time without wiping prior history. */
internal class JourneyTrail {
    private val points = ArrayDeque<GeoPoint>()
    private var candidate: GeoPoint? = null
    private var candidateTime = Long.MIN_VALUE
    private var lastAcceptedTime = Long.MIN_VALUE

    fun append(point: GeoPoint, time: Long): Boolean {
        if (time <= lastAcceptedTime) return false
        val last = points.lastOrNull()
        if (last != null) {
            val elapsedSeconds = ((time - lastAcceptedTime) / 1000.0).coerceAtLeast(1.0)
            // Allow up to ~40 m/s (144 km/h) plus a 50m GPS accuracy cushion before treating a jump as a glitch.
            val maxReasonableMeters = maxOf(50.0, elapsedSeconds * 40.0)
            if (haversineMeters(last, point) > maxReasonableMeters) {
                val previous = candidate
                val previousTime = candidateTime
                candidate = point
                candidateTime = time
                if (previous == null) return false
                val confirmElapsed = ((time - previousTime) / 1000.0).coerceAtLeast(1.0)
                val confirmLimit = maxOf(50.0, confirmElapsed * 40.0)
                if (haversineMeters(previous, point) > confirmLimit) return false
                // Confirmed real relocation after a GPS gap: keep existing trail intact and continue from here.
                if (points.lastOrNull() != previous) points.addLast(previous)
            }
        }
        candidate = null
        candidateTime = Long.MIN_VALUE
        lastAcceptedTime = time
        if (points.lastOrNull() != point) points.addLast(point)
        while (points.size > 1000) points.removeFirst()
        return true
    }

    fun snapshot(): List<GeoPoint> = points.toList()

    fun line(): String? {
        if (points.size < 2) return null
        val coordinates = JSONArray()
        for (point in points) coordinates.put(JSONArray().put(point.longitude).put(point.latitude))
        return JSONObject().put("type", "LineString").put("coordinates", coordinates).toString()
    }
}
