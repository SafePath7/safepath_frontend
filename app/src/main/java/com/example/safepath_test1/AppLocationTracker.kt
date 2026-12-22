package com.example.safepath_test1

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.safepath_test1.model.GeoPoint

/** Observes foreground location while permission is available and the UI is started. */
@Composable
internal fun AppLocationTracker(
    context: Context,
    enabled: Boolean,
    onLocation: (GeoPoint, Boolean, Long) -> Unit,
) {
    val currentCallback by rememberUpdatedState(onLocation)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, enabled, lifecycleOwner) {
        if (!enabled) {
            onDispose { }
        } else {
            val manager = context.getSystemService(LocationManager::class.java)
            if (manager == null) {
                onDispose { }
            } else {
                var lastGpsElapsedMs = 0L
                val listener = LocationListener { location ->
                    if (!isValidLocation(location)) return@LocationListener
                    val now = SystemClock.elapsedRealtime()
                    if (location.provider == LocationManager.GPS_PROVIDER) {
                        lastGpsElapsedMs = now
                    } else if (now - lastGpsElapsedMs < 15_000L && location.accuracy > 35f) {
                        // Prefer recent accurate GPS fixes over coarse network jumps.
                        return@LocationListener
                    }
                    currentCallback(GeoPoint(location.latitude, location.longitude), true, location.time)
                }
                val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                var registered = false

                fun startUpdates() {
                    if (registered) return
                    val availableProviders = runCatching { manager.allProviders }.getOrDefault(emptyList())
                    val lastKnown = providers.mapNotNull { provider ->
                        if (provider !in availableProviders) return@mapNotNull null
                        try {
                            manager.getLastKnownLocation(provider)?.takeIf(::isValidLocation)
                        } catch (exception: SecurityException) {
                            Log.w("SafePathApp", "No permission to read last known location from $provider", exception)
                            null
                        } catch (exception: IllegalArgumentException) {
                            null
                        }
                    }
                    lastKnown.maxByOrNull { it.time }?.let {
                        currentCallback(GeoPoint(it.latitude, it.longitude), false, it.time)
                    }
                    providers.forEach { provider ->
                        if (provider !in availableProviders) return@forEach
                        try {
                            manager.requestLocationUpdates(provider, 5_000L, 5f, listener)
                            registered = true
                        } catch (exception: SecurityException) {
                            Log.w("SafePathApp", "No permission to request updates from $provider", exception)
                        } catch (exception: IllegalArgumentException) {
                            Log.w("SafePathApp", "Location provider unavailable: $provider", exception)
                        }
                    }
                }

                fun stopUpdates() {
                    if (!registered) return
                    registered = false
                    runCatching { manager.removeUpdates(listener) }
                }

                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> startUpdates()
                        Lifecycle.Event.ON_STOP -> stopUpdates()
                        else -> Unit
                    }
                }
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    startUpdates()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    stopUpdates()
                }
            }
        }
    }
}

private fun isValidLocation(location: Location): Boolean =
    location.latitude.isFinite() && location.longitude.isFinite() &&
        location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0
