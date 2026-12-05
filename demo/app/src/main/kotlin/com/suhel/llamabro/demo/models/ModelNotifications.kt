package com.suhel.llamabro.demo.models

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.work.DownloadNotifications
import com.suhel.llamabro.hub.work.RunningDownload

/**
 * The SDK worker's notifications (`llamabro-hub-work`, D75) in the app's words: a model by its own name on every
 * surface (D50), and "Downloading Qwen3.5 0.8B" over the SDK's size, time left, bar and Cancel.
 * A tap on any of them goes where [downloads] says, the Downloads page (D226).
 */
class ModelNotifications(private val downloads: (Context) -> Intent) : DownloadNotifications() {
    override fun displayName(model: HfModel): String = Names.of(model)

    override fun downloading(context: Context, download: RunningDownload): Notification =
        downloadingBuilder(context, download)
            .setContentTitle(context.getString(R.string.models_notification_downloading, Names.of(download.model)))
            .setContentIntent(openDownloads(context))
            .build()

    override fun finished(context: Context, model: HfModel): Notification? =
        finishedBuilder(context, model).setContentIntent(openDownloads(context)).build()

    override fun failed(context: Context, model: HfModel, error: Exception): Notification? =
        failedBuilder(context, model, error).setContentIntent(openDownloads(context)).build()

    private fun openDownloads(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST,
            downloads(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private companion object {
        /** Its own, so it never shares an intent with the app's other notifications. */
        const val REQUEST = 20
    }
}
