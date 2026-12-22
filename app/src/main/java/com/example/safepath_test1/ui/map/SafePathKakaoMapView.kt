package com.example.safepath_test1.ui.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.kakao.vectormap.GestureType
import kotlinx.coroutines.Dispatchers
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
internal const val JourneyRouteColor = "#1769E0"
internal const val JourneyHistoryColor = "#CF303D"

private data class FacilityViewport(
    val zoom: Int,
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    fun covers(viewport: FacilityViewport): Boolean =
        zoom == viewport.zoom && south <= viewport.south && west <= viewport.west &&
            north >= viewport.north && east >= viewport.east

    fun buffered(): FacilityViewport {
        val latitudeMargin = (north - south) * 0.2
        val longitudeMargin = (east - west) * 0.2
        return copy(
            south = (south - latitudeMargin).coerceAtLeast(-90.0),
            west = (west - longitudeMargin).coerceAtLeast(-180.0),
            north = (north + latitudeMargin).coerceAtMost(90.0),
            east = (east + longitudeMargin).coerceAtMost(180.0),
        )
    }
}

private data class FacilitySnapshot(
    val viewport: FacilityViewport,
    val result: com.example.safepath_test1.api.ServerFacilities,
    val retry: Int,
    val fetchedAt: Long,
)
private const val MaxCctvLabels = 2_000
private const val MaxStreetlightLabels = 4_000

private object MapAssetCache {
    private val facilityStyles = java.util.concurrent.ConcurrentHashMap<String, LabelStyles>()
    private val locationBitmaps = java.util.concurrent.ConcurrentHashMap<Boolean, Bitmap>()
    private val positionBitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val tagBitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val dotBitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    fun facilityStyle(context: android.content.Context, assetName: String): LabelStyles? =
        facilityStyles[assetName] ?: runCatching {
            val bitmap = context.assets.open(assetName).use { stream ->
                requireNotNull(BitmapFactory.decodeStream(stream)) { "Cannot decode facility marker" }
            }
            val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
            if (scaled !== bitmap) bitmap.recycle()
            LabelStyles.from(LabelStyle.from(scaled).setAnchorPoint(0.5f, 0.95f).setZoomLevel(14)).also {
                facilityStyles.putIfAbsent(assetName, it)
            }
        }.onFailure { Log.w(MapTag, "Failed to decode marker asset $assetName", it) }.getOrNull()

    fun locationBitmap(context: android.content.Context, destination: Boolean): Bitmap? =
        locationBitmaps[destination] ?: runCatching {
            val source = context.assets.open("location_destination_markers.png").use {
                requireNotNull(BitmapFactory.decodeStream(it)) { "Cannot decode location marker" }
            }
            val left = if (destination) 0.54f else 0.10f
            val top = if (destination) 0.06f else 0.12f
            val right = if (destination) 0.83f else 0.49f
            val bottom = if (destination) 0.98f else 0.94f
            val x = (source.width * left).toInt()
            val y = (source.height * top).toInt()
            val cropped = Bitmap.createBitmap(
                source, x, y,
                ((source.width * right).toInt() - x).coerceAtLeast(1),
                ((source.height * bottom).toInt() - y).coerceAtLeast(1),
            )
            val density = context.applicationContext.resources.displayMetrics.density
            val height = ((if (destination) 36 else 28) * density).toInt().coerceAtLeast(1)
            val width = (height.toFloat() * cropped.width / cropped.height).toInt().coerceAtLeast(1)
            val result = Bitmap.createScaledBitmap(cropped, width, height, true)
            if (cropped !== result && cropped !== source) cropped.recycle()
            if (source !== result) source.recycle()
            locationBitmaps.putIfAbsent(destination, result) ?: result
        }.onFailure { Log.w(MapTag, "Failed to decode location marker", it) }.getOrNull()

    fun positionBitmap(density: Float, hexColor: String): Bitmap {
        val key = "${(density * 10).toInt()}:$hexColor"
        return positionBitmaps.getOrPut(key) { journeyPositionBitmap(density, hexColor) }
    }

    fun tagBitmap(label: String, color: Int): Bitmap =
        tagBitmaps.getOrPut("$label:$color") {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
            val width = paint.measureText(label).toInt() + 20
            Bitmap.createBitmap(width, 46, Bitmap.Config.ARGB_8888).also { bitmap ->
                Canvas(bitmap).apply {
                    paint.color = color
                    drawRoundRect(0f, 0f, width.toFloat(), 46f, 12f, 12f, paint)
                    paint.color = Color.WHITE
                    drawText(label, 10f, 33f, paint)
                }
            }
        }

    fun dotBitmap(size: Int, fillColor: Int, strokeWidth: Int): Bitmap =
        dotBitmaps.getOrPut("$size:$fillColor:$strokeWidth") { createDotBitmap(size, fillColor, strokeWidth) }
}

@Composable
fun SafePathKakaoMapView(
    currentLocation: GeoPoint?,
    hasLocationPermission: Boolean,
    recenterToken: Int,
    followPosition: Boolean = false,
    modifier: Modifier = Modifier,
    showSafetyFacilities: Boolean = true,
    destinationPoint: GeoPoint? = null,
    routeLineGeoJson: String? = null,
    routeLineColor: String = JourneyRouteColor,
    onMapClick: ((GeoPoint) -> Unit)? = null,
    alternativeRouteLines: List<Pair<String, String>> = emptyList(),
    travelledRouteGeoJson: String? = null,
    currentMarkerColor: String = JourneyRouteColor,
    originPoint: GeoPoint? = null,
    viewerLocation: GeoPoint? = null,
    facilityRetry: Int = 0,
    fitRouteInView: Boolean = false,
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
    val mapView = remember(context, lifecycleOwner) { MapView(context) }
    val mapBackend = remember(context) { com.example.safepath_test1.api.MapBackend(context) }
    var kakaoMap by remember { mutableStateOf<KakaoMap?>(null) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var hasCentered by remember { mutableStateOf(false) }
    var lastRecenterToken by remember { mutableIntStateOf(recenterToken) }
    var settledCamera by remember { mutableStateOf<com.kakao.vectormap.camera.CameraPosition?>(null) }
    var browsingMap by remember { mutableStateOf(false) }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    var facilityViewport by remember { mutableStateOf<FacilityViewport?>(null) }
    val facilityCache = remember { ArrayDeque<FacilitySnapshot>() }
    var renderedFacilities by remember(kakaoMap) { mutableStateOf<FacilitySnapshot?>(null) }

    LaunchedEffect(kakaoMap, settledCamera, mapSize) {
        val map = kakaoMap ?: return@LaunchedEffect
        if (mapSize.width <= 0 || mapSize.height <= 0) return@LaunchedEffect
        val camera = settledCamera ?: map.cameraPosition
        val center = camera?.position ?: (latestCurrentLocation ?: latestFallback ?: latestDestination ?: SeoulFallback).let { LatLng.from(it.latitude, it.longitude) }
        val zoomLevel = camera?.zoomLevel ?: map.zoomLevel
        val corners = listOfNotNull(
            map.fromScreenPoint(0, 0),
            map.fromScreenPoint(mapSize.width - 1, 0),
            map.fromScreenPoint(0, mapSize.height - 1),
            map.fromScreenPoint(mapSize.width - 1, mapSize.height - 1),
        )
        // Screen projection may not be ready when the map first lays out or when tilted.
        val extent = 0.015 * Math.pow(2.0, (16 - zoomLevel).coerceIn(-4, 9).toDouble())
        val hasBounds = corners.size == 4 &&
            corners.maxOf { it.latitude } > corners.minOf { it.latitude } &&
            corners.maxOf { it.longitude } > corners.minOf { it.longitude }
        val south = (if (hasBounds) corners.minOf { it.latitude } else center.latitude - extent).coerceIn(-90.0, 90.0)
        val west = (if (hasBounds) corners.minOf { it.longitude } else center.longitude - extent).coerceIn(-180.0, 180.0)
        val north = (if (hasBounds) corners.maxOf { it.latitude } else center.latitude + extent).coerceIn(-90.0, 90.0)
        val east = (if (hasBounds) corners.maxOf { it.longitude } else center.longitude + extent).coerceIn(-180.0, 180.0)
        if (south >= north || west >= east) return@LaunchedEffect
        // Kakao SDK zoom increases as the camera moves closer. The API's level goes the other way.
        val level = (19 - zoomLevel).coerceIn(1, 14)
        val zoom = if (north - south > 0.06 || east - west > 0.06) level.coerceAtLeast(4) else level
        facilityViewport = FacilityViewport(zoom, south, west, north, east)
    }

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
                    mapError = "지도를 불러오지 못했습니다. 네트워크와 지도 설정을 확인해 주세요."
                }
            },
            object : KakaoMapReadyCallback() {
                override fun getPosition(): LatLng {
                    val center = latestCurrentLocation ?: latestFallback ?: latestDestination ?: SeoulFallback
                    return LatLng.from(center.latitude, center.longitude)
                }

                override fun getZoomLevel(): Int = 16

                override fun onMapReady(map: KakaoMap) {
                    mapError = null
                    kakaoMap = map
                    map.setOnCameraMoveStartListener { _, gesture ->
                        if (gesture != GestureType.Unknown) browsingMap = true
                    }
                    map.setOnCameraMoveEndListener { _, position, _ -> settledCamera = position }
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

    androidx.compose.foundation.layout.Box(modifier = modifier) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize().onSizeChanged { mapSize = it },
        )
        mapError?.let { message ->
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                androidx.compose.material3.Text(message)
            }
        }
    }

    LaunchedEffect(kakaoMap, mapSize, fitRouteInView, routeLineGeoJson, travelledRouteGeoJson) {
        val map = kakaoMap ?: return@LaunchedEffect
        if (!fitRouteInView || mapSize.width <= 0 || mapSize.height <= 0) return@LaunchedEffect
        val points = listOfNotNull(routeLineGeoJson, travelledRouteGeoJson).flatMap { parseRoutePoints(it) }
        if (points.distinct().size < 2) return@LaunchedEffect
        val bounds = com.kakao.vectormap.LatLngBounds(
            LatLng.from(points.maxOf { it.latitude }, points.maxOf { it.longitude }),
            LatLng.from(points.minOf { it.latitude }, points.minOf { it.longitude }),
        )
        map.moveCamera(CameraUpdateFactory.fitMapPoints(bounds, 40))
        hasCentered = true
    }

    LaunchedEffect(kakaoMap, currentLocation, recenterToken, followPosition) {
        val map = kakaoMap ?: return@LaunchedEffect
        if (fitRouteInView && (routeLineGeoJson != null || travelledRouteGeoJson != null)) return@LaunchedEffect
        val location = currentLocation ?: return@LaunchedEffect
        val recenterRequested = recenterToken != lastRecenterToken
        if (recenterRequested) browsingMap = false
        val shouldRecenter = recenterRequested || (!browsingMap && (followPosition || !hasCentered))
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
            val density = context.applicationContext.resources.displayMetrics.density
            layer.addLabel(
                LabelOptions.from(LatLng.from(currentLocation.latitude, currentLocation.longitude))
                    .setStyles(MapAssetCache.positionBitmap(density, currentMarkerColor))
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
        originPoint?.let {
            layer.addLabel(LabelOptions.from(LatLng.from(it.latitude, it.longitude)).setStyles(MapAssetCache.tagBitmap("출발지", Color.DKGRAY)))
        }
        viewerLocation?.let {
            layer.addLabel(LabelOptions.from(LatLng.from(it.latitude, it.longitude)).setStyles(MapAssetCache.tagBitmap("내 위치", Color.rgb(36, 94, 175))))
        }
        destinationPoint?.let { point ->
            val bitmap = MapAssetCache.locationBitmap(context, true) ?: MapAssetCache.dotBitmap(32, Color.parseColor(JourneyRouteColor), 3)
            layer.addLabel(LabelOptions.from(LatLng.from(point.latitude, point.longitude)).setStyles(bitmap))
        }
    }

    LaunchedEffect(kakaoMap, showSafetyFacilities, facilityViewport, facilityRetry) {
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
        val viewport = facilityViewport ?: return@LaunchedEffect
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = facilityCache.firstOrNull {
            it.retry == facilityRetry && now - it.fetchedAt < 60_000L && it.viewport.covers(viewport)
        }
        val snapshot = cached ?: try {
            kotlinx.coroutines.delay(200)
            val bounds = viewport.buffered()
            val result = mapBackend.facilities(bounds.zoom, bounds.south, bounds.west, bounds.north, bounds.east)
            check(result.mode == "MARKER" || result.mode == "CLUSTER")
            FacilitySnapshot(bounds, result, facilityRetry, android.os.SystemClock.elapsedRealtime()).also {
                facilityCache.addFirst(it)
                if (facilityCache.size > 6) facilityCache.removeLast()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(MapTag, "안전시설 조회 실패", e)
            types.forEach { (type, _, _) -> latestFacilityStatus(type, false) }
            return@LaunchedEffect
        }
        types.forEach { (type, _, _) -> latestFacilityStatus(type, true) }
        if (renderedFacilities === snapshot) return@LaunchedEffect
        renderedFacilities = snapshot
        val result = snapshot.result
        val facilities = result.facilities.orEmpty().distinctBy { it.id }
        layers.forEach { (_, layer, _) -> layer.removeAll() }
        otherLayer?.removeAll()
        layers.forEach { (type, layer, icon) ->
            val maxCount = when (type) {
                com.example.safepath_test1.location.FacilityType.CCTV -> MaxCctvLabels
                com.example.safepath_test1.location.FacilityType.LIGHT -> MaxStreetlightLabels
                else -> Int.MAX_VALUE
            }
            val matching = facilities.asSequence().filter { facility ->
                when (type) {
                    com.example.safepath_test1.location.FacilityType.CCTV -> facility.facilityType == "CCTV"
                    com.example.safepath_test1.location.FacilityType.LIGHT -> facility.facilityType == "SECURITY_LIGHT"
                    com.example.safepath_test1.location.FacilityType.BELL -> facility.facilityType == "EMERGENCY_CALL_BOX"
                    com.example.safepath_test1.location.FacilityType.POLICE -> facility.facilityType == "POLICE"
                    com.example.safepath_test1.location.FacilityType.FIRE -> facility.facilityType == "FIRE"
                }
            }.filter { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
                .take(maxCount)
                .toList()
            if (matching.isNotEmpty()) {
                val style = withContext(Dispatchers.IO) { MapAssetCache.facilityStyle(context, icon) }
                if (style != null) {
                    layer.addLodLabels(matching.map { LabelOptions.from(LatLng.from(it.latitude, it.longitude)).setStyles(style) })
                }
            }
        }
        // Preserve visibility for every server type, including newly introduced ones.
        val knownTypes = setOf("CCTV", "SECURITY_LIGHT", "EMERGENCY_CALL_BOX", "POLICE", "FIRE")
        val otherFacilities = facilities.filter { it.facilityType !in knownTypes && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
        if (otherFacilities.isNotEmpty()) {
            val hasGuardianStore = otherFacilities.any { it.facilityType == "SAFETY_GUARDIAN_STORE" }
            val guardianStoreStyle = if (hasGuardianStore) {
                withContext(Dispatchers.IO) { MapAssetCache.facilityStyle(context, "사랑의 집 지도 핀 아이콘.png") }
            } else null
            val otherStyle = MapAssetCache.dotBitmap(30, Color.parseColor("#666666"), 3)
            val otherLabels = otherFacilities.map { facility ->
                val label = LabelOptions.from(LatLng.from(facility.latitude, facility.longitude))
                if (facility.facilityType == "SAFETY_GUARDIAN_STORE" && guardianStoreStyle != null) label.setStyles(guardianStoreStyle)
                else label.setStyles(otherStyle)
            }
            otherLayer?.addLodLabels(otherLabels)
        }

        val clusterLabels = result.clusters.orEmpty().mapNotNull { cluster ->
            if (cluster.latitude !in -90.0..90.0 || cluster.longitude !in -180.0..180.0 || cluster.count <= 0) {
                return@mapNotNull null
            }
            val bitmap = createDotBitmap(68, Color.rgb(36, 94, 175), 3)
            Canvas(bitmap).drawText(
                if (cluster.count > 999) "999+" else cluster.count.toString(),
                34f, 42f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textAlign = Paint.Align.CENTER
                    textSize = 21f
                },
            )
            LabelOptions.from(LatLng.from(cluster.latitude, cluster.longitude)).setStyles(bitmap)
        }
        if (clusterLabels.isNotEmpty()) otherLayer?.addLodLabels(clusterLabels)
    }

    LaunchedEffect(
        kakaoMap,
        routeLineGeoJson,
        routeLineColor,
        alternativeRouteLines,
        travelledRouteGeoJson,
    ) {
        val layer = kakaoMap?.routeLineManager?.layer ?: return@LaunchedEffect
        layer.removeAll()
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
        fun drawLine(geoJson: String?, color: Int, width: Float, outline: Float) {
            val points = parseRoutePoints(geoJson)
            if (points.size < 2) return
            val styles = RouteLineStylesSet.from(
                RouteLineStyles.from(RouteLineStyle.from(width, color, outline, Color.WHITE))
            )
            layer.addRouteLine(RouteLineOptions.from(RouteLineSegment.from(points, styles.getStyles(0))).setStylesSet(styles))
        }
        val color = runCatching { Color.parseColor(routeLineColor) }.getOrElse { Color.parseColor(JourneyRouteColor) }
        drawLine(routeLineGeoJson, color, 9f, 3f)
        drawLine(travelledRouteGeoJson, Color.parseColor(JourneyHistoryColor), 5f, 1f)
    }
}

private fun journeyPositionBitmap(density: Float, hexColor: String): Bitmap {
    val size = (30 * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val center = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val canvas = Canvas(bitmap)
    paint.color = Color.argb(72, 23, 45, 57)
    canvas.drawCircle(center, center, center, paint)
    paint.color = Color.WHITE
    canvas.drawCircle(center, center, center * .86f, paint)
    paint.color = Color.parseColor(hexColor)
    canvas.drawCircle(center, center, center * .61f, paint)
    return bitmap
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
