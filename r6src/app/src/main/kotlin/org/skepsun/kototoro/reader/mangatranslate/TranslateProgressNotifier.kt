package org.skepsun.kototoro.reader.mangatranslate

import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import org.skepsun.kototoro.R
import org.skepsun.kototoro.core.util.ext.checkNotificationPermission

/**
 * One notification that follows a chapter translation, updated in place. It disappears when the
 * queue is empty, and turns into a short finished notice when the chapter is done.
 */
object TranslateProgressNotifier {

    private const val CHANNEL_ID = "translation"
    const val NOTIFICATION_ID = 0x5452414E

    /** The foreground notification of the translation service. */
    fun build(context: Context, done: Int, total: Int): android.app.Notification {
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_translate)
            .setContentTitle(context.getString(R.string.translate_chapter))
            .setContentText(if (total > 0) "$done / $total" else "…")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openApp(context))
        if (total > 0) {
            builder.setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun progress(context: Context, done: Int, total: Int) {
        if (total <= 0) return
        ensureChannel(context)
        if (!context.checkNotificationPermission(CHANNEL_ID)) return
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context, done, total))
        }
    }

    fun finished(context: Context, done: Int, total: Int) {
        ensureChannel(context)
        if (!context.checkNotificationPermission(CHANNEL_ID)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_translate)
            .setContentTitle(context.getString(R.string.translate_chapter))
            .setContentText("$done / $total")
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setOngoing(false)
            .setTimeoutAfter(6000L)
            .setContentIntent(openApp(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun openApp(context: Context): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return runCatching {
            PendingIntentCompat.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT, false)
        }.getOrNull()
    }

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName("Chapter translation")
            .setDescription("Progress while a chapter is translated")
            .build()
        runCatching { NotificationManagerCompat.from(context).createNotificationChannel(channel) }
    }
}
