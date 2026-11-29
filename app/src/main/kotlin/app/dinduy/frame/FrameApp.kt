package app.dinduy.frame

import android.app.Application
import android.os.StrictMode
import app.dinduy.frame.engine.AppSettings
import app.dinduy.frame.engine.CrashRecovery
import app.dinduy.frame.engine.ExportCoordinator
import app.dinduy.frame.engine.FrameLog

/** Application: installs crash recovery, detects an interrupted export, and in debug builds turns on StrictMode. */
class FrameApp : Application() {
    lateinit var settings: AppSettings
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects().detectActivityLeaks().penaltyLog().build())
        }
        settings = AppSettings(this)
        CrashRecovery.get(this).install()
        ExportCoordinator.checkInterrupted(this)
        FrameLog.i("app", "started v${BuildConfig.VERSION_NAME}")
    }
}
