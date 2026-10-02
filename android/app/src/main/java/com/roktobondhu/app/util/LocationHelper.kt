package com.roktobondhu.app.util

import android.annotation.SuppressLint
import android.content.Context
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/** Wraps FusedLocationProviderClient. Callers are responsible for having
 *  already obtained ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION before
 *  calling [getCurrentLocation] -- see PermissionsX usage in each Activity. */
class LocationHelper(context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    @SuppressLint("MissingPermission")
    fun getCurrentLocation(onResult: (lat: Double, lng: Double) -> Unit, onError: (Exception) -> Unit) {
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(0)
            .setDurationMillis(10_000)
            .build()

        client.getCurrentLocation(request, null)
            .addOnSuccessListener { location ->
                if (location != null) {
                    onResult(location.latitude, location.longitude)
                } else {
                    onError(Exception("Location unavailable -- please make sure location/GPS is turned on"))
                }
            }
            .addOnFailureListener { e -> onError(e) }
    }
}
