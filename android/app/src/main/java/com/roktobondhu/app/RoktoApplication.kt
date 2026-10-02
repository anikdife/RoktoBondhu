package com.roktobondhu.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import org.osmdroid.config.Configuration
import com.roktobondhu.app.util.LocaleManager

class RoktoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        configureOsmdroid()
    }

    /** One-time setup for the free OpenStreetMap-tile map used by the
     *  Register/Create-Request location pickers. Two things the OSM tile
     *  usage policy requires: a real User-Agent (so requests aren't mistaken
     *  for abuse and rate-limited/blocked) and a cache path -- pointed at
     *  this app's own external-files dir so no WRITE_EXTERNAL_STORAGE
     *  permission needs to be added to the manifest. */
    private fun configureOsmdroid() {
        val config = Configuration.getInstance()
        config.userAgentValue = packageName
        val cacheDir = getExternalFilesDir(null) ?: filesDir
        config.osmdroidBasePath = cacheDir
        config.osmdroidTileCache = java.io.File(cacheDir, "osmdroid-tiles")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_EMERGENCY,
                getString(R.string.emergency_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.emergency_channel_description)
                enableVibration(true)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_EMERGENCY = "emergency_requests"
    }
}
