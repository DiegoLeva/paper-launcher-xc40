package com.matteolobello.launcher.volvo.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Coordinate → «via, città» con il Geocoder del telefono (locale italiano), fuori dal main
 * thread, con una cache per coordinate arrotondate (circa 10 metri).
 */
class AddressResolver(private val context: Context) {

    private val cache = ConcurrentHashMap<String, String>()

    suspend fun resolve(latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        val key = "%.4f,%.4f".format(Locale.ROOT, latitude, longitude)
        cache[key]?.let { return it }
        val address = withContext(Dispatchers.IO) { geocode(latitude, longitude) } ?: return null
        val text = format(address) ?: return null
        cache[key] = text
        return text
    }

    private suspend fun geocode(latitude: Double, longitude: Double): Address? {
        val geocoder = Geocoder(context, Locale.ITALY)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun format(a: Address): String? {
        val street = listOfNotNull(a.thoroughfare, a.subThoroughfare).joinToString(" ").ifBlank { null }
        val city = a.locality ?: a.subAdminArea ?: a.adminArea
        return listOfNotNull(street, city).joinToString(", ").ifBlank { a.getAddressLine(0) }
    }
}
