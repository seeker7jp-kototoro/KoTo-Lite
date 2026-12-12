package org.skepsun.kototoro.reader.mangatranslate

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps a chapter translation alive while the app is in the background or the screen is off, and
 * shows its progress as the foreground notification. The translation itself runs in
 * [TranslateRunner]; this service is what stops Android from freezing that work.
 */
class TranslateService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground(0, 0)
        acquireWakeLock()
        if (watch == null) {
            watch = scope.launch {
                TranslateRunner.chapterState.collect { state ->
                    if (state == null || !state.running) {
                        stopSelf()
                    } else {
                        startInForeground(state.done, state.total)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startInForeground(done: Int, total: Int) {
        val notification = TranslateProgressNotifier.build(this, done, total)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    TranslateProgressNotifier.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(TranslateProgressNotifier.NOTIFICATION_ID, notification)
            }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = runCatching {
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kotolite:chapter-translation").apply {
                setReferenceCounted(false)
                acquire(60L * 60L * 1000L)
            }
        }.getOrNull()
    }

    override fun onDestroy() {
        watch?.cancel()
        watch = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        scope.cancel()
        TranslateProgressNotifier.cancel(this)
        super.onDestroy()
    }

    companion object {

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TranslateService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, TranslateService::class.java)) }
        }
    }
}
