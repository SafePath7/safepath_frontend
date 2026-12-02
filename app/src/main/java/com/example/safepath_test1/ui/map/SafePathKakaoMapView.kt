package com.example.safepath_test1.ui.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.safepath_test1.model.GeoPoint
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.MapView
import com.kakao.vectormap.camera.CameraUpdateFactory
import com.kakao.vectormap.label.LabelLayerOptions
import com.kakao.vectormap.label.LabelOptions
import com.kakao.vectormap.label.LabelStyle
import com.kakao.vectormap.label.LabelStyles
import com.kakao.vectormap.route.RouteLineOptions
import com.kakao.vectormap.route.RouteLineSegment
import com.kakao.vectormap.route.RouteLineStyle
import com.kakao.vectormap.route.RouteLineStyles
import com.kakao.vectormap.route.RouteLineStylesSet
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val SeoulFallback = GeoPoint(37.5665, 126.9780)
private const val MapTag = "SafePathKakaoMapView"
private const val CctvLayerId = "safepath-cctv"
private const val LightLayerId = "safepath-streetlight"
private const val BellLayerId = "safepath-emergency-bell"
private const val FireLayerId = "safepath-fire-stations"
private const val PoliceLayerId = "safepath-police"
private const val LocationLayerId = "safepath-current-location"
private const val DestinationLayerId = "safepath-destination"
private const val FacilityDisplayRadiusMeters = 5_000.0
private const val MaxCctvLabels = 2_000
private const val MaxStreetlightLabels = 4_000

@Composable
fun SafePathKakaoMapView(
    currentLocation: GeoPoint?,
    hasLocationPermission: Boolean,
    recenterToken: Int,
    modifier: Modifier = Modifier,
    showSafetyFacilities: Boolean = true,
    destinationPoint: GeoPoint? = null,
    routeLineGeoJson: String? = null,
    routeLineColor: String = "#5FA8D3",
    onMapClick: ((GeoPoint) -> Unit)? = null,
    alternativeRouteLines: List<Pair<String, String>> = emptyList(),
    remainingRouteGeoJson: String? = null,
    currentMarkerColor: String = "#5FA8D3",
    originPoint: GeoPoint? = null,
    viewerLocation: GeoPoint? = null,
    facilityRetry: Int = 0,
    onFacilityStatus: (com.example.safepath_test1.location.FacilityType, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val application = context.applicationContext as com.example.safepath_test1.SafePathApplication
    if (!application.isMapAvailable) {
        androidx.compose.foundation.layout.Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.Text("이 기기에서 지도를 표시할 수 없어요.")
        }
        return
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnMapClick by rememberUpdatedState(onMapClick)
    val latestCurrentLocation by rememberUpdatedState(currentLocation)
    val latestFallback by rememberUpdatedState(viewerLocation ?: originPoint)
    val latestDestination by rememberUpdatedState(destinationPoint)
    val latestFacilityStatus by rememberUpdatedState(onFacilityStatus)
    val mapView = remember(context) { MapView(context) }
    val mapBackend = remember(context) { com.example.safepath_test1.api.MapBackend(context) }
    val facilityCache = remember { mutableMapOf<Pair<Int, Int>, Pair<Long, List<com.example.safepath_test1.api.ServerFacility>>>() }
    var facilityCacheTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            val now = android.os.SystemClock.elapsedRealtime()
            if (facilityCache.values.any { now - it.first >= 5 * 60_000L }) facilityCacheTick++
        }
    }

    var kakaoMap by remember { mutableStateOf<KakaoMap?>(null) }
    var hasCentered by remember { mutableStateOf(false) }
    var lastRecenterToken by remember { mutableIntStateOf(recenterToken) }
    var facilityCenter by remember { mutableStateOf(currentLocation ?: SeoulFallback) }
    val facilityLatitudeBucket = (facilityCenter.latitude * 100.0).roundToInt()
    val facilityLongitudeBucket = (facilityCenter.longitude * 100.0).roundToInt()

    // 화면 생명주기에 지도 자원을 맞추고 화면을 떠날 때 리스너와 지도를 해제한다.
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.resume()
                Lifecycle.Event.ON_PAUSE -> mapView.pause()
                else -> Unit
            }
        }
        mapView.start(
            object : MapLifeCycleCallback() {
                override fun onMapDestroy() = Unit

                override fun onMapError(error: Exception) {
                    Log.e(MapTag, "Kakao map failed to start", error)
                }
            },
            object : KakaoMapReadyCallback() {
                override fun getPosition(): LatLng {
                    val center = latestCurrentLocation ?: latestFallback ?: latestDestination ?: SeoulFallback
                    return LatLng.from(center.latitude, center.longitude)
                }

                override fun getZoomLevel(): Int = 16

                override fun onMapReady(map: KakaoMap) {
                    facilityCenter = latestCurrentLocation ?: latestFallback ?: latestDestination ?: SeoulFallback
                    kakaoMap = map
                    map.setOnCameraMoveEndListener { _, position, _ ->
                        facilityCenter = GeoPoint(position.position.latitude, position.position.longitude)
                    }
                    map.setOnMapClickListener { _, position, _, _ ->
                        latestOnMapClick?.invoke(GeoPoint(position.latitude, position.longitude))
                    }
                }
            },
        )
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.pause()
            mapView.finish()
            kakaoMap = null
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    LaunchedEffect(kakaoMap, currentLocation, recenterToken) {
        val map = kakaoMap ?: return@LaunchedEffect
        val location = currentLocation ?: return@LaunchedEffect
        val shouldRecenter = !hasCentered || recenterToken != lastRecenterToken
        if (shouldRecenter) {
            map.moveCamera(
                CameraUpdateFactory.newCenterPosition(
                    LatLng.from(location.latitude, location.longitude),
                    16,
                )
            )
            hasCentered = true
            lastRecenterToken = recenterToken
        }
    }

    LaunchedEffect(kakaoMap, currentLocation, hasLocationPermission, currentMarkerColor) {
        val map = kakaoMap ?: return@LaunchedEffect
        val manager = map.labelManager ?: return@LaunchedEffect
        val layer =
            manager.getLayer(LocationLayerId)
                ?: manager.addLayer(LabelLayerOptions.from(LocationLayerId).setZOrder(7_000))
                ?: return@LaunchedEffect
        layer.removeAll()
        if (hasLocationPermission && currentLocation != null) {
            layer.addLabel(
                LabelOptions.from(LatLng.from(currentLocation.latitude, currentLocation.longitude))
                    .setStyles(locationMarkerBitmap(context, false))
            )
        }
    }

    LaunchedEffect(kakaoMap, destinationPoint, originPoint, viewerLocation) {
        val map = kakaoMap ?: return@LaunchedEffect
        val manager = map.labelManager ?: return@LaunchedEffect
        val layer =
            manager.getLayer(DestinationLayerId)
                ?: manager.addLayer(LabelLayerOptions.from(DestinationLayerId).setZOrder(8_000))
                ?: return@LaunchedEffect
        layer.removeAll()
        fun marker(point: GeoPoint, label: String, color: Int) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
            val width = paint.measureText(label).toInt() + 20
            val bitmap = Bitmap.createBitmap(width, 46, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                paint.color = color
                drawRoundRect(0f, 0f, width.toFloat(), 46f, 12f, 12f, paint)
                paint.color = Color.WHITE
                drawText(label, 10f, 33f, paint)
            }
            layer.addLabel(LabelOptions.from(LatLng.from(point.latitude, point.longitude)).setStyles(bitmap))
        }
        originPoint?.let { marker(it, "출발지", Color.DKGRAY) }
        viewerLocation?.let { marker(it, "내 위치", Color.rgb(36, 94, 175)) }
        if (originPoint != null && destinationPoint != null) {
            layer.addLabel(LabelOptions.from(LatLng.from(destinationPoint.latitude, destinationPoint.longitude))
                .setStyles(locationMarkerBitmap(context, true)))
            return@LaunchedEffect
        }
        destinationPoint?.let { point ->
            layer.addLabel(
                LabelOptions.from(LatLng.from(point.latitude, point.longitude))
                    .setStyles(locationMarkerBitmap(context, true))
            )
        }
    }

    LaunchedEffect(kakaoMap, showSafetyFacilities, facilityLatitudeBucket, facilityLongitudeBucket, facilityRetry, facilityCacheTick) {
        val manager = kakaoMap?.labelManager ?: return@LaunchedEffect
        val types = listOf(
            Triple(com.example.safepath_test1.location.FacilityType.CCTV, CctvLayerId, "marker_cctv.png"),
            Triple(com.example.safepath_test1.location.FacilityType.LIGHT, LightLayerId, "marker_streetlight.png"),
            Triple(com.example.safepath_test1.location.FacilityType.BELL, BellLayerId, "marker_safety_bell.png"),
            Triple(com.example.safepath_test1.location.FacilityType.POLICE, PoliceLayerId, "marker_police_station.png"),
            Triple(com.example.safepath_test1.location.FacilityType.FIRE, FireLayerId, "marker_fire_station.png"),
        )
        val layers = types.mapNotNull { (type, id, icon) ->
            val layer = manager.getLodLayer(id) ?: manager.addLodLayer(LabelLayerOptions.from(id).setLodRadius(45f).setZOrder(5_000))
            layer?.let { Triple(type, it, icon) }
        }
        val otherLayer = manager.getLodLayer("safepath-other-facilities")
            ?: manager.addLodLayer(LabelLayerOptions.from("safepath-other-facilities").setLodRadius(45f).setZOrder(5_000))
        layers.forEach { (_, layer, _) -> layer.setVisible(showSafetyFacilities) }
        otherLayer?.setVisible(showSafetyFacilities)
        if (!showSafetyFacilities) return@LaunchedEffect
        val cacheKey = facilityLatitudeBucket to facilityLongitudeBucket
        val now = android.os.SystemClock.elapsedRealtime()
        facilityCache.entries.removeAll { now - it.value.first >= 5 * 60_000L }
        val facilities = try {
            if (!facilityCache.containsKey(cacheKey)) {
                var response: com.example.safepath_test1.api.ServerFacilities? = null
                for (attempt in 0..2) {
                    try {
                        response = mapBackend.facilities(facilityLatitudeBucket / 100.0, facilityLongitudeBucket / 100.0)
                        break
                    } catch (error: java.io.IOException) {
                        if (attempt == 2) throw error
                        kotlinx.coroutines.delay(500L * (attempt + 1))
                    }
                }
                val result = checkNotNull(response)
                check(result.mode == "MARKER") { "Unexpected facility response mode" }
                facilityCache[cacheKey] = android.os.SystemClock.elapsedRealtime() to result.facilities
            }
            facilityCache.values.asSequence().flatMap { it.second.asSequence() }.distinctBy { it.id }.toList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            Log.w(MapTag, "안전시설 조회 실패", e)
            types.forEach { (type, _, _) -> latestFacilityStatus(type, false) }
            return@LaunchedEffect
        }
        layers.forEach { (_, layer, _) -> layer.removeAll() }
        otherLayer?.removeAll()
        layers.forEach { (type, layer, icon) ->
            latestFacilityStatus(type, true)
            val style = facilityMarkerStyle(context, icon)
            val labels = facilities.asSequence().filter { facility ->
                when (type) {
                    com.example.safepath_test1.location.FacilityType.CCTV -> facility.facilityType == "CCTV"
                    com.example.safepath_test1.location.FacilityType.LIGHT -> facility.facilityType == "SECURITY_LIGHT"
                    com.example.safepath_test1.location.FacilityType.BELL -> facility.facilityType == "EMERGENCY_CALL_BOX"
                    com.example.safepath_test1.location.FacilityType.POLICE -> facility.facilityType == "POLICE"
                    com.example.safepath_test1.location.FacilityType.FIRE -> facility.facilityType == "FIRE"
                }
            }.filter { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
                .map { LabelOptions.from(LatLng.from(it.latitude, it.longitude)).setStyles(style) }.toList()
            if (labels.isNotEmpty()) layer.addLodLabels(labels)
        }
        // Preserve visibility for every server type, including newly introduced ones.
        val knownTypes = setOf("CCTV", "SECURITY_LIGHT", "EMERGENCY_CALL_BOX", "POLICE", "FIRE")
        val guardianStoreStyle = facilityMarkerStyle(context, "사랑의 집 지도 핀 아이콘.png")
        val otherStyle = createDotBitmap(30, Color.parseColor("#666666"), 3)
        val otherLabels = facilities.filter { it.facilityType !in knownTypes && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
            .map { facility ->
                val label = LabelOptions.from(LatLng.from(facility.latitude, facility.longitude))
                if (facility.facilityType == "SAFETY_GUARDIAN_STORE") label.setStyles(guardianStoreStyle)
                else label.setStyles(otherStyle)
            }
        if (otherLabels.isNotEmpty()) otherLayer?.addLodLabels(otherLabels)

        // 다음 이동에서 기다리는 시간을 줄이도록 현재 위치 주변을 미리 조회한다.
        kotlinx.coroutines.coroutineScope {
            listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).forEach { (latOffset, lngOffset) ->
                val nearbyKey = (facilityLatitudeBucket + latOffset) to (facilityLongitudeBucket + lngOffset)
                if (!facilityCache.containsKey(nearbyKey)) launch {
                    try {
                        val response = mapBackend.facilities(nearbyKey.first / 100.0, nearbyKey.second / 100.0)
                        if (response.mode == "MARKER") {
                            facilityCache[nearbyKey] = android.os.SystemClock.elapsedRealtime() to response.facilities
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.d(MapTag, "주변 안전시설 사전 조회 실패", error)
                    }
                }
            }
        }
    }

    LaunchedEffect(
        kakaoMap,
        routeLineGeoJson,
        routeLineColor,
        alternativeRouteLines,
        remainingRouteGeoJson,
    ) {
        val layer = kakaoMap?.routeLineManager?.layer ?: return@LaunchedEffect
        layer.removeAll()
        val remainingPoints = parseRoutePoints(remainingRouteGeoJson)
        val dashedStyle =
            RouteLineStylesSet.from(
                RouteLineStyles.from(RouteLineStyle.from(5f, Color.parseColor("#5FA8D3")))
            )
        remainingPoints.zipWithNext().forEach { (start, end) ->
            val distance = FloatArray(1)
            android.location.Location.distanceBetween(
                start.latitude,
                start.longitude,
                end.latitude,
                end.longitude,
                distance,
            )
            val steps = kotlin.math.ceil(distance[0] / 10.0).toInt().coerceIn(1, 500)
            for (index in 0 until steps step 2) {
                fun interpolate(fraction: Double) =
                    LatLng.from(
                        start.latitude + (end.latitude - start.latitude) * fraction,
                        start.longitude + (end.longitude - start.longitude) * fraction,
                    )
                val dash =
                    listOf(
                        interpolate(index.toDouble() / steps),
                        interpolate((index + 1).coerceAtMost(steps).toDouble() / steps),
                    )
                layer.addRouteLine(
                    RouteLineOptions.from(RouteLineSegment.from(dash, dashedStyle.getStyles(0)))
                        .setStylesSet(dashedStyle)
                )
            }
        }
        alternativeRouteLines.forEach { (geoJson, hexColor) ->
            val alternativePoints = parseRoutePoints(geoJson)
            if (alternativePoints.size >= 2) {
                val alternativeStyle =
                    RouteLineStyles.from(
                        RouteLineStyle.from(5f, Color.parseColor(hexColor), 2f, Color.WHITE)
                    )
                val alternativeSet = RouteLineStylesSet.from(alternativeStyle)
                layer.addRouteLine(
                    RouteLineOptions.from(
                            RouteLineSegment.from(alternativePoints, alternativeSet.getStyles(0))
                        )
                        .setStylesSet(alternativeSet)
                )
            }
        }
        val points = parseRoutePoints(routeLineGeoJson)
        if (points.size < 2) return@LaunchedEffect
        val color = runCatching { Color.parseColor(routeLineColor) }.getOrDefault(Color.BLUE)
        val style = RouteLineStyles.from(RouteLineStyle.from(7f, color, 4f, Color.WHITE))
        val stylesSet = RouteLineStylesSet.from(style)
        val segment = RouteLineSegment.from(points, stylesSet.getStyles(0))
        layer.addRouteLine(RouteLineOptions.from(segment).setStylesSet(stylesSet))
    }
}

private fun locationMarkerBitmap(context: android.content.Context, destination: Boolean): Bitmap {
    val source = context.assets.open("location_destination_markers.png").use { BitmapFactory.decodeStream(it) }
    val left = if (destination) 0.54f else 0.10f
    val top = if (destination) 0.06f else 0.12f
    val right = if (destination) 0.83f else 0.49f
    val bottom = if (destination) 0.98f else 0.94f
    val x = (source.width * left).toInt()
    val y = (source.height * top).toInt()
    val cropped = Bitmap.createBitmap(source, x, y, (source.width * right).toInt() - x, (source.height * bottom).toInt() - y)
    val density = context.resources.displayMetrics.density
    val height = ((if (destination) 36 else 28) * density).toInt()
    val width = (height.toFloat() * cropped.width / cropped.height).toInt().coerceAtLeast(1)
    val result = Bitmap.createScaledBitmap(cropped, width, height, true)
    if (cropped !== result && cropped !== source) cropped.recycle()
    if (source !== result) source.recycle()
    return result
}

private fun parseRoutePoints(geoJson: String?): List<LatLng> {
    if (geoJson.isNullOrBlank()) return emptyList()
    return try {
        val coordinates = JSONObject(geoJson).optJSONArray("coordinates") ?: return emptyList()
        buildList {
            for (index in 0 until coordinates.length()) {
                val coordinate = coordinates.optJSONArray(index) ?: continue
                val longitude = coordinate.optDouble(0, Double.NaN)
                val latitude = coordinate.optDouble(1, Double.NaN)
                if (latitude.isFinite() && longitude.isFinite())
                    add(LatLng.from(latitude, longitude))
            }
        }
    } catch (exception: Exception) {
        Log.e(MapTag, "Failed to parse route GeoJSON", exception)
        emptyList()
    }
}

private fun facilityMarkerStyle(context: android.content.Context, assetName: String): LabelStyles {
    val bitmap = context.assets.open(assetName).use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream)) { "Cannot decode facility marker" }
    }
    val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
    if (scaled !== bitmap) bitmap.recycle()
    return LabelStyles.from(LabelStyle.from(scaled).setAnchorPoint(0.5f, 0.95f).setZoomLevel(14))
}

private fun createDotBitmap(size: Int, fillColor: Int, strokeWidth: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    if (strokeWidth > 0) {
        canvas.drawCircle(
            center,
            center,
            center,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE },
        )
    }
    canvas.drawCircle(
        center,
        center,
        center - strokeWidth,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor },
    )
    return bitmap
}
