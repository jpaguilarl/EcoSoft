package com.ecosoft.app.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.ecosoft.app.domain.model.GeoPoint
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.resume

/** Location contract; null means "no usable fix" without throwing. */
interface LocationProvider {
    suspend fun current(): GeoPoint?
}

/**
 * One foreground reading, followed by recent cached readings from Android
 * and Play Services. Accuracy is kept for the report UI.
 */
@Singleton
class FusedLocationProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationProvider {

    @SuppressLint("MissingPermission")
    override suspend fun current(): GeoPoint? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext null
        val client = LocationServices.getFusedLocationProviderClient(context)

        val fresh = try {
            withTimeoutOrNull(TIMEOUT_MS) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val tokenSource = com.google.android.gms.tasks.CancellationTokenSource()
                    continuation.invokeOnCancellation { tokenSource.cancel() }
                    val priority = if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        Priority.PRIORITY_HIGH_ACCURACY
                    } else {
                        Priority.PRIORITY_BALANCED_POWER_ACCURACY
                    }
                    val request = CurrentLocationRequest.Builder()
                        .setPriority(priority)
                        .setMaxUpdateAgeMillis(30_000L)
                        .setDurationMillis(TIMEOUT_MS - 500L)
                        .build()
                    client.getCurrentLocation(request, tokenSource.token)
                        .addOnSuccessListener { location ->
                            if (continuation.isActive) continuation.resume(location)
                        }
                        .addOnFailureListener { if (continuation.isActive) continuation.resume(null) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

        val recentFix = fresh?.toGeoPoint()
        if (recentFix?.accuracyM?.let { it <= 100f } == true) return@withContext recentFix

        val manager = context.getSystemService(LocationManager::class.java)
        val cached = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).mapNotNull { source ->
            runCatching { manager?.getLastKnownLocation(source) }.getOrNull()?.toGeoPoint()
        }
        val fusedCache = runCatching { withTimeoutOrNull(1_500L) { lastKnown(client) } }.getOrNull()?.toGeoPoint()
        (cached + listOfNotNull(recentFix, fusedCache)).minByOrNull { it.accuracyM ?: Float.MAX_VALUE }
    }

    @SuppressLint("MissingPermission")
    private suspend fun lastKnown(client: com.google.android.gms.location.FusedLocationProviderClient): Location? =
        suspendCancellableCoroutine<Location?> { continuation ->
            client.lastLocation
                .addOnSuccessListener { location -> if (continuation.isActive) continuation.resume(location) }
                .addOnFailureListener { if (continuation.isActive) continuation.resume(null) }
        }

    private fun Location.toGeoPoint(): GeoPoint? {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L
        if (ageMs !in 0..LAST_KNOWN_MAX_AGE_MS || !hasAccuracy() || accuracy !in 0f..MAX_ACCURACY_M) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return GeoPoint(
            latitude = latitude,
            longitude = longitude,
            accuracyM = accuracy,
            capturedAtEpochMs = time,
        )
    }

    private fun hasPermission(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val LAST_KNOWN_MAX_AGE_MS = 5 * 60 * 1000L
        const val MAX_ACCURACY_M = 3_000f
    }
}
