package com.ravenous.browser

import android.content.SharedPreferences
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession

object PrivacyOptions {
    fun apply(
        runtime: GeckoRuntime,
        preferences: SharedPreferences,
        sessions: List<GeckoSession>
    ) {
        val etpEnabled = preferences.getBoolean("privacy_etp", true)
        var antiTracking = 0
        if (etpEnabled) {
            antiTracking = if (preferences.getBoolean("privacy_scripts", true)) {
                // ContentBlocking.AntiTracking.AD | ANALYTIC | SOCIAL | STP | CRYPTOMINING (0x56)
                ContentBlocking.AntiTracking.AD or
                    ContentBlocking.AntiTracking.ANALYTIC or
                    ContentBlocking.AntiTracking.SOCIAL or
                    ContentBlocking.AntiTracking.CRYPTOMINING
            } else {
                // 0x42
                ContentBlocking.AntiTracking.AD or
                    ContentBlocking.AntiTracking.CRYPTOMINING
            }
            if (preferences.getBoolean("privacy_social", true)) {
                antiTracking = antiTracking or 264 // STP | SOCIAL
            }
            if (preferences.getBoolean("privacy_fingerprint", true)) {
                antiTracking = antiTracking or 128 // FINGERPRINTING
            }
        }

        val contentBlocking = runtime.settings.contentBlocking
        contentBlocking.setAntiTracking(antiTracking)
        contentBlocking.setEnhancedTrackingProtectionLevel(
            if (etpEnabled) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.NONE
        )
        contentBlocking.setStrictSocialTrackingProtection(
            etpEnabled && preferences.getBoolean("privacy_social", true)
        )
        runtime.settings.setFingerprintingProtection(
            etpEnabled && preferences.getBoolean("privacy_fingerprint", true)
        )
        runtime.settings.setTrustedRecursiveResolverUri("https://mozilla.cloudflare-dns.com/dns-query")
        runtime.settings.setTrustedRecursiveResolverMode(
            if (preferences.getBoolean("privacy_doh", false)) {
                GeckoRuntimeSettings.TRR_MODE_ONLY
            } else {
                GeckoRuntimeSettings.TRR_MODE_OFF
            }
        )
        runtime.settings.setAllowInsecureConnections(
            if (preferences.getBoolean("privacy_https", false)) {
                GeckoRuntimeSettings.HTTPS_ONLY
            } else {
                GeckoRuntimeSettings.ALLOW_ALL
            }
        )
        for (session in sessions) {
            session.settings.useTrackingProtection = etpEnabled
        }
    }
}
