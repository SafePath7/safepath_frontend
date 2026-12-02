package com.example.safepath_test1.location

import kotlin.math.cos

data class SafetyFacility(val latitude: Double, val longitude: Double, val address: String = "" )

object SafetyRepository {
    internal fun facilitiesInsideRouteBounds(
        facilities: List<SafetyFacility>,
        route: List<SafetyFacility>,
        paddingMeters: Double,
    ): List<SafetyFacility> {
        if (route.isEmpty()) return emptyList()
        val centerLatitude = route.sumOf { it.latitude } / route.size
        val latitudePadding = paddingMeters / 111_320.0
        val longitudeScale = (111_320.0 * cos(Math.toRadians(centerLatitude))).coerceAtLeast(1.0)
        val longitudePadding = paddingMeters / longitudeScale
        val minLatitude = route.minOf { it.latitude } - latitudePadding
        val maxLatitude = route.maxOf { it.latitude } + latitudePadding
        val minLongitude = route.minOf { it.longitude } - longitudePadding
        val maxLongitude = route.maxOf { it.longitude } + longitudePadding
        return facilities.filter {
            it.latitude in minLatitude..maxLatitude && it.longitude in minLongitude..maxLongitude
        }
    }

    /** 특정 지점 주변의 시설만 반환해 지도 라벨이 수만 개 생성되는 것을 방지한다. */
    internal fun facilitiesNearPoint(
        facilities: List<SafetyFacility>,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        limit: Int,
    ): List<SafetyFacility> {
        if (limit <= 0 || radiusMeters <= 0.0) return emptyList()
        val latitudePadding = radiusMeters / 111_320.0
        val longitudeScale = (111_320.0 * cos(Math.toRadians(latitude))).coerceAtLeast(1.0)
        val longitudePadding = radiusMeters / longitudeScale
        return facilities
            .asSequence()
            .filter {
                it.latitude in (latitude - latitudePadding)..(latitude + latitudePadding) &&
                    it.longitude in (longitude - longitudePadding)..(longitude + longitudePadding)
            }
            .filter { distanceInMeters(latitude, longitude, it.latitude, it.longitude) <= radiusMeters }
            .sortedBy { distanceInMeters(latitude, longitude, it.latitude, it.longitude) }
            .take(limit)
            .toList()
    }

    private fun distanceInMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a =
            Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) *
                    Math.cos(Math.toRadians(lat2)) *
                    Math.sin(dLon / 2) *
                    Math.sin(dLon / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return r * c
    }

}
