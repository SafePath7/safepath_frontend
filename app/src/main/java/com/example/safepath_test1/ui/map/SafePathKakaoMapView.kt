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
                    .setStyles(createDotBitmap(22, Color.parseColor(currentMarkerColor), 4))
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
            marker(destinationPoint, "목적지", Color.rgb(27, 73, 101))
            return@LaunchedEffect
        }
        destinationPoint?.let { point ->
            layer.addLabel(
                LabelOptions.from(LatLng.from(point.latitude, point.longitude))
                    .setStyles(createDotBitmap(26, Color.parseColor("#1B4965"), 5))
            )
        }
    }

    LaunchedEffect(kakaoMap, showSafetyFacilities, facilityLatitudeBucket, facilityLongitudeBucket, facilityRetry) {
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
        layers.forEach { (_, layer, _) -> layer.setVisible(showSafetyFacilities); layer.removeAll() }
        otherLayer?.setVisible(showSafetyFacilities)
        otherLayer?.removeAll()
        if (!showSafetyFacilities) return@LaunchedEffect
        val facilities = try {
            val response = com.example.safepath_test1.api.MapBackend(context).facilities(facilityLatitudeBucket / 100.0, facilityLongitudeBucket / 100.0)
            check(response.mode == "MARKER") { "Unexpected facility response mode" }
            response.facilities
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            Log.w(MapTag, "안전시설 조회 실패", e)
            types.forEach { (type, _, _) -> latestFacilityStatus(type, false) }
            return@LaunchedEffect
        }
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
        val otherLabels = facilities.filter { it.facilityType !in knownTypes && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
            .map { facility ->
                val color = if (facility.facilityType == "SAFETY_GUARDIAN_STORE") "#6A3FB5" else "#666666"
                LabelOptions.from(LatLng.from(facility.latitude, facility.longitude))
                    .setStyles(createDotBitmap(30, Color.parseColor(color), 3))
            }
        if (otherLabels.isNotEmpty()) otherLayer?.addLodLabels(otherLabels)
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
