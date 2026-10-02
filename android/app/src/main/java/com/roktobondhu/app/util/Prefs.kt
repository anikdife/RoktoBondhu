package com.roktobondhu.app.util

import android.content.Context

/** Thin SharedPreferences wrapper -- no encryption, nothing sensitive is
 *  stored here (the Firebase ID token is kept in memory via FirebaseAuth
 *  itself, not duplicated into prefs). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("rokto_prefs", Context.MODE_PRIVATE)

    var isRegistered: Boolean
        get() = sp.getBoolean(KEY_REGISTERED, false)
        set(value) {
            sp.edit().putBoolean(KEY_REGISTERED, value).apply()
        }

    var cachedFcmToken: String?
        get() = sp.getString(KEY_FCM_TOKEN, null)
        set(value) {
            sp.edit().putString(KEY_FCM_TOKEN, value).apply()
        }

    /** Falls back to central Dhaka if we've never gotten a GPS fix yet. */
    var lastKnownLat: Double
        get() = sp.getString(KEY_LAT, null)?.toDoubleOrNull() ?: 23.8103
        set(value) {
            sp.edit().putString(KEY_LAT, value.toString()).apply()
        }

    var lastKnownLng: Double
        get() = sp.getString(KEY_LNG, null)?.toDoubleOrNull() ?: 90.4125
        set(value) {
            sp.edit().putString(KEY_LNG, value.toString()).apply()
        }

    companion object {
        private const val KEY_REGISTERED = "is_registered"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_LAT = "last_lat"
        private const val KEY_LNG = "last_lng"
    }
}
