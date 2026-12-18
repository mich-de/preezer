package it.michde.preezer

import android.app.Application
import android.os.Process
import it.michde.preezer.data.CrashLog

/** Application: registra l'ultimo crash non gestito prima di lasciare il processo al sistema. */
class PreezerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            CrashLog.record(this, thread, error)
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
    }
}
