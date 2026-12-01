package app.dinduy.frame

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.dinduy.frame.engine.ExportCoordinator
import app.dinduy.frame.engine.ExportOutcome
import app.dinduy.frame.engine.ExportProgress
import app.dinduy.frame.engine.FrameLog
import app.dinduy.frame.engine.ProjectExporter
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Runs exports in a foreground service so they survive the app going to the background.
 * Uses the media-processing type on Android 15+, data-sync on Android 14, and a plain service before that.
 */
class ExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var name = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            ExportCoordinator.cancel()
            return START_NOT_STICKY
        }
        ensureChannel()
        val pending = ExportCoordinator.takePending()
        if (pending == null) {
            // Android requires startForeground after startForegroundService even when there is nothing to do.
            startForegroundCompat(buildProgress(0f, ""))
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }
        val (project, settings) = pending
        name = project.name
        startForegroundCompat(buildProgress(0f, name))
        job = scope.launch {
            ExportCoordinator.setCancelHook { job?.cancel() }
            val outcome: ExportOutcome = try {
                ProjectExporter(this@ExportService).export(project, settings) { p ->
                    ExportCoordinator.report(p)
                    notifyProgress(p)
                }
            } catch (e: CancellationException) {
                ExportOutcome.Cancelled
            } catch (e: Throwable) {
                FrameLog.e("export-service", "export crashed", e)
                ExportOutcome.Failure(app.dinduy.frame.engine.ExportError.UNKNOWN)
            }
            ExportCoordinator.finish(this@ExportService, outcome)
            notifyResult(outcome)
            stopForegroundAndSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // The system ran out of foreground time: stop cleanly instead of being killed.
        ExportCoordinator.cancel()
        stopForegroundAndSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun startForegroundCompat(n: Notification) {
        val type = when {
            Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, n, type)
        } catch (e: Exception) {
            // Some Android versions reject a type; retry untyped so the export can still run.
            FrameLog.e("export-service", "startForeground($type) failed", e)
            runCatching { ServiceCompat.startForeground(this, NOTIF_ID, n, 0) }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(UiR.string.notif_channel_export), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun buildProgress(fraction: Float, title: String): Notification {
        val cancel = PendingIntent.getService(this, 1, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(UiR.string.notif_exporting, title))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (fraction * 100).toInt(), fraction <= 0f)
            .addAction(0, getString(UiR.string.action_cancel), cancel)
            .build()
    }

    private var lastNotifyMs = 0L

    /** The renderer reports every frame; the notification only needs a refresh about twice a second. */
    private fun notifyProgress(p: ExportProgress) {
        val now = System.currentTimeMillis()
        if (now - lastNotifyMs < 500 && p.fraction < 0.99f) return
        lastNotifyMs = now
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildProgress(p.fraction, name)) }
    }

    private fun notifyResult(outcome: ExportOutcome) {
        val nm = getSystemService(NotificationManager::class.java)
        val text = when (outcome) {
            is ExportOutcome.Success -> getString(UiR.string.notif_export_done, outcome.displayName)
            is ExportOutcome.Failure -> getString(UiR.string.notif_export_failed)
            ExportOutcome.Cancelled -> getString(UiR.string.notif_export_cancelled)
        }
        nm.notify(
            NOTIF_ID + 1,
            NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(getString(UiR.string.app_name))
                .setContentText(text).setContentIntent(openAppIntent()).setAutoCancel(true).build(),
        )
        nm.cancel(NOTIF_ID)
    }

    companion object {
        const val CHANNEL = "export"
        const val NOTIF_ID = 4101
        const val ACTION_CANCEL = "app.dinduy.frame.CANCEL_EXPORT"
    }
}
