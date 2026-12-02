package com.arkaedan.nexttrain.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** One-shot location fixes using the platform LocationManager (no Google Play services needed). */
class LocationProvider(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun hasPermission(): Boolean = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** A recent cached fix, if the device has one. */
    fun lastKnown(): Location? {
        if (!hasPermission()) return null
        return try {
            providers().mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (_: SecurityException) {
            null
        }
    }

    /**
     * A fresh fix, or null if none arrives within [timeoutMs]. Asks every enabled provider at
     * once and takes the first answer, since the fused provider alone can be slow or absent.
     */
    suspend fun current(timeoutMs: Long = 15_000): Location? {
        if (!hasPermission()) return null
        val providers = providers().ifEmpty { return null }
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val signals = providers.map { CancellationSignal() }
                var pending = providers.size
                cont.invokeOnCancellation { signals.forEach(CancellationSignal::cancel) }
                // Callbacks arrive on the main thread, so the counter needs no synchronisation.
                fun onResult(location: Location?) {
                    pending--
                    if (!cont.isActive) return
                    if (location != null) {
                        signals.forEach(CancellationSignal::cancel)
                        cont.resume(location)
                    } else if (pending == 0) {
                        cont.resume(null)
                    }
                }
                providers.forEachIndexed { i, provider ->
                    try {
                        manager.getCurrentLocation(provider, signals[i], ContextCompat.getMainExecutor(context), ::onResult)
                    } catch (_: SecurityException) {
                        onResult(null)
                    }
                }
            }
        }
    }

    private fun providers(): List<String> =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { manager.isProviderEnabled(it) }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
