package com.ravenous.browser

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

object TorrentNetworkPolicy {
    const val WIFI = "torrent_allow_wifi"
    const val MOBILE = "torrent_allow_mobile"
    const val WAITING = "Waiting for allowed network"

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)

    fun allows(
        allowWifi: Boolean,
        allowMobile: Boolean,
        connected: Boolean,
        isWifi: Boolean,
        isMobile: Boolean
    ): Boolean {
        if (!connected) return false
        if (!isWifi && !isMobile) return allowWifi && allowMobile
        if (isWifi && !allowWifi) return false
        if (isMobile && !allowMobile) return false
        return true
    }

    fun isAllowed(context: Context): Boolean {
        val prefs = preferences(context)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val allowWifi = prefs.getBoolean(WIFI, true)
        val allowMobile = prefs.getBoolean(MOBILE, true)
        val connected = caps != null
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isMobile = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        return allows(allowWifi, allowMobile, connected, isWifi, isMobile)
    }
}
