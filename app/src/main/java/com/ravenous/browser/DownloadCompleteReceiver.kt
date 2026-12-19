package com.ravenous.browser

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadCompleteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        val ids = context.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)
            .getStringSet("download_ids", emptySet())
            ?: emptySet()
        if (!ids.contains(downloadId.toString())) return

        val pendingResult = goAsync()
        Thread {
            try {
                BrowserDownloads(context).startQueued()
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}
