package com.example.safepath_test1.ui.home

import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.wear.haversineMeters
import org.json.JSONArray
import org.json.JSONObject

/** A second nearby fix can establish a new segment after a gap, without drawing a jump. */
internal class JourneyTrail {
    private val points = ArrayDeque<GeoPoint>()
    private var candidate: GeoPoint? = null
    private var timestamp = Long.MIN_VALUE

    fun append(point: GeoPoint, time: Long): Boolean {
        if (time <= timestamp) return false
        timestamp = time
        val last = points.lastOrNull()
        if (last != null && haversineMeters(last, point) >= 15) {
            val previous = candidate
            candidate = point
            if (previous == null || haversineMeters(previous, point) >= 15) return false
            points.clear()
            points.addLast(previous)
        }
        candidate = null
        if (points.lastOrNull() != point) points.addLast(point)
        if (points.size > 1000) points.removeFirst()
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
